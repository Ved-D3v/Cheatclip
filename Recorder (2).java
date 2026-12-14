package com.cheatclip.clip;

import com.cheatclip.config.CheatConfig;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Built-in rolling recorder. No external app, no OBS.
 * <p>
 * Cost control for weak PCs:
 * - the frame read-back is asynchronous (no GPU stall); downscaling happens on the encoder thread;
 * - capture only runs at the configured fps (default 15);
 * - downscaled pixels are converted to JPEG on a low-priority background thread;
 * - if that thread falls behind, frames are dropped rather than queued (never stalls the game);
 * - the ring buffer lives in RAM, hard-capped by maxRingMb.
 */
public final class Recorder {
	private static final Object LOCK = new Object();
	private static final ArrayDeque<Frame> RING = new ArrayDeque<>();
	private static long ringBytes;

	private static long lastCaptureNs;

	private static final AtomicInteger INFLIGHT = new AtomicInteger();
	private static final ExecutorService ENCODER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "CheatClip-Encoder");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});
	private static ImageWriter writer; // only touched from the encoder thread

	private Recorder() {}

	/** Called once per rendered frame on the render thread (end of world rendering). */
	public static void onFrame() {
		CheatConfig c = CheatConfig.get();
		if (!c.recordingNeeded() || c.replayMode()) {
			clear();
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}

		long now = System.nanoTime();
		long interval = 1_000_000_000L / Math.max(1, c.fps);
		if (now - lastCaptureNs < interval) {
			return;
		}
		lastCaptureNs = now;
		if (INFLIGHT.get() >= 3) {
			return; // encoder is behind: drop this frame, keep the game smooth
		}

		RenderTarget main = mc.getMainRenderTarget();
		if (mc.getWindow().getWidth() <= 0 || mc.getWindow().getHeight() <= 0) {
			return;
		}
		final int quality = c.jpegQuality;
		final int targetH = c.height;
		INFLIGHT.incrementAndGet();
		try {
			// Asynchronous read-back of the finished frame; downscale + JPEG happen on the encoder thread.
			Screenshot.takeScreenshot(main, image -> {
				try {
					ENCODER.execute(() -> {
						try {
							Frame f = encode(image, targetH, quality, now);
							if (f != null) {
								add(f);
							}
						} catch (Throwable t) {
							System.err.println("[CheatClip] encode failed: " + t);
						} finally {
							image.close();
							INFLIGHT.decrementAndGet();
						}
					});
				} catch (Throwable t) {
					image.close();
					INFLIGHT.decrementAndGet();
				}
			});
		} catch (Throwable t) {
			INFLIGHT.decrementAndGet();
			System.err.println("[CheatClip] capture failed: " + t);
		}
	}

	/** Box-filter downscale (2x2 taps) to the configured height, then JPEG. Runs off the render thread. */
	private static Frame encode(NativeImage img, int targetHeight, int qualityPercent, long ts) throws Exception {
		int iw = img.getWidth();
		int ih = img.getHeight();
		int h = Math.min(targetHeight, ih) & ~1;
		int w = ((int) Math.round(h * (double) iw / ih)) & ~1;
		if (w < 16 || h < 16) {
			return null;
		}
		BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		int[] data = ((DataBufferInt) bi.getRaster().getDataBuffer()).getData();
		double fx = iw / (double) w;
		double fy = ih / (double) h;
		int i = 0;
		for (int y = 0; y < h; y++) {
			int y0 = Math.min(ih - 1, (int) (y * fy));
			int y1 = Math.min(ih - 1, (int) (y * fy + fy * 0.5));
			for (int x = 0; x < w; x++) {
				int x0 = Math.min(iw - 1, (int) (x * fx));
				int x1 = Math.min(iw - 1, (int) (x * fx + fx * 0.5));
				int p0 = img.getPixel(x0, y0);
				int p1 = img.getPixel(x1, y0);
				int p2 = img.getPixel(x0, y1);
				int p3 = img.getPixel(x1, y1);
				int r = (((p0 >> 16) & 0xFF) + ((p1 >> 16) & 0xFF) + ((p2 >> 16) & 0xFF) + ((p3 >> 16) & 0xFF)) >> 2;
				int g = (((p0 >> 8) & 0xFF) + ((p1 >> 8) & 0xFF) + ((p2 >> 8) & 0xFF) + ((p3 >> 8) & 0xFF)) >> 2;
				int b = ((p0 & 0xFF) + (p1 & 0xFF) + (p2 & 0xFF) + (p3 & 0xFF)) >> 2;
				data[i++] = (r << 16) | (g << 8) | b;
			}
		}
		if (writer == null) {
			writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		}
		ImageWriteParam param = writer.getDefaultWriteParam();
		param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
		param.setCompressionQuality(qualityPercent / 100f);
		ByteArrayOutputStream bos = new ByteArrayOutputStream(w * h / 8);
		try (ImageOutputStream ios = ImageIO.createImageOutputStream(bos)) {
			writer.setOutput(ios);
			writer.write(null, new IIOImage(bi, null, null), param);
		}
		return new Frame(ts, bos.toByteArray(), w, h);
	}

	private static void add(Frame f) {
		CheatConfig c = CheatConfig.get();
		long keepNs = (c.clipSeconds + c.postRollSeconds + 3L) * 1_000_000_000L;
		long maxBytes = c.maxRingMb * 1024L * 1024L;
		synchronized (LOCK) {
			RING.addLast(f);
			ringBytes += f.jpeg().length;
			while (!RING.isEmpty() && (ringBytes > maxBytes || f.tsNs() - RING.peekFirst().tsNs() > keepNs)) {
				ringBytes -= RING.pollFirst().jpeg().length;
			}
		}
	}

	/** Copy the frames between the two timestamps (all with the same size as the newest one). */
	public static List<Frame> snapshot(long fromNs, long toNs) {
		List<Frame> out = new ArrayList<>();
		synchronized (LOCK) {
			Frame last = RING.peekLast();
			if (last == null) {
				return out;
			}
			for (Frame f : RING) {
				if (f.tsNs() >= fromNs && f.tsNs() <= toNs && f.w() == last.w() && f.h() == last.h()) {
					out.add(f);
				}
			}
		}
		return out;
	}

	public static void clear() {
		synchronized (LOCK) {
			RING.clear();
			ringBytes = 0;
		}
	}

	/** Seconds of video currently buffered. */
	public static double bufferedSeconds() {
		synchronized (LOCK) {
			if (RING.size() < 2) {
				return 0;
			}
			return (RING.peekLast().tsNs() - RING.peekFirst().tsNs()) / 1e9;
		}
	}

	public static double bufferedMb() {
		synchronized (LOCK) {
			return ringBytes / (1024.0 * 1024.0);
		}
	}
}
