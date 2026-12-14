package com.cheatclip.gui;

import com.cheatclip.clip.Avi;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * In-game clip playback that cannot lag the game.
 * <p>
 * - the file is read and indexed on a background thread;
 * - JPEG decoding happens on a second background thread that always decodes only the frame the
 * timeline currently wants (slow decode = skipped frames, never a stalled render);
 * - the render thread uploads at most one finished frame per render call.
 */
public final class ClipPlayer implements AutoCloseable {
	private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("cheatclip", "clip_preview");

	private record Decoded(int index, NativeImage image) {}

	private final byte[] data;
	private final Avi.Info info;
	private final DynamicTexture texture;

	private final AtomicReference<Decoded> ready = new AtomicReference<>();
	private volatile int wanted = 0;
	private volatile boolean closed;
	private int shown = -1;

	private double posSec;
	private boolean playing = true;
	private long lastUpdateNs = System.nanoTime();

	private ClipPlayer(byte[] data, Avi.Info info) {
		this.data = data;
		this.info = info;
		this.texture = new DynamicTexture(() -> "cheatclip_preview", new NativeImage(info.width(), info.height(), false));
		Minecraft.getInstance().getTextureManager().register(TEXTURE, texture);

		Thread t = new Thread(this::decodeLoop, "CheatClip-Decoder");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	/** Load a clip off-thread; the callback runs on the main thread with the ready player (or null on failure). */
	public static void open(Path file, Consumer<ClipPlayer> callback) {
		Thread t = new Thread(() -> {
			try {
				byte[] bytes = Files.readAllBytes(file);
				Avi.Info info = Avi.parse(bytes);
				if (info.frames() == 0) {
					throw new IllegalStateException("empty clip");
				}
				Minecraft.getInstance().execute(() -> callback.accept(new ClipPlayer(bytes, info)));
			} catch (Throwable e) {
				System.err.println("[CheatClip] Could not open clip: " + e);
				Minecraft.getInstance().execute(() -> callback.accept(null));
			}
		}, "CheatClip-Loader");
		t.setDaemon(true);
		t.start();
	}

	private void decodeLoop() {
		int done = -1;
		while (!closed) {
			int want = wanted;
			if (want == done) {
				try {
					Thread.sleep(4);
				} catch (InterruptedException e) {
					return;
				}
				continue;
			}
			try {
				BufferedImage bi = ImageIO.read(new ByteArrayInputStream(data, info.offsets()[want], info.lengths()[want]));
				if (bi != null && !closed) {
					int w = info.width();
					int h = info.height();
					NativeImage img = new NativeImage(w, h, false);
					for (int y = 0; y < h; y++) {
						for (int x = 0; x < w; x++) {
							img.setPixel(x, y, 0xFF000000 | bi.getRGB(x, y)); // ARGB
						}
					}
					Decoded prev = ready.getAndSet(new Decoded(want, img));
					if (prev != null) {
						prev.image().close();
					}
				}
			} catch (Throwable ignored) {
				// a bad frame is simply skipped
			}
			done = want;
		}
	}

	/** Advance the timeline and upload a finished frame if there is one. Call once per render. */
	public void update() {
		long now = System.nanoTime();
		if (playing) {
			posSec += (now - lastUpdateNs) / 1e9;
			if (posSec >= info.durationSeconds()) {
				posSec = info.durationSeconds();
				playing = false;
			}
		}
		lastUpdateNs = now;
		wanted = Math.max(0, Math.min(info.frames() - 1, (int) (posSec * info.fps())));

		Decoded d = ready.getAndSet(null);
		if (d != null) {
			NativeImage old = texture.getPixels();
			texture.setPixels(d.image());
			texture.upload();
			if (old != null) {
				old.close();
			}
			shown = d.index();
		}
	}

	public void togglePlay() {
		if (!playing && posSec >= info.durationSeconds() - 0.01) {
			posSec = 0;
		}
		playing = !playing;
		lastUpdateNs = System.nanoTime();
	}

	public void restart() {
		posSec = 0;
		playing = true;
		lastUpdateNs = System.nanoTime();
	}

	public void seek(double fraction) {
		posSec = Math.max(0, Math.min(1, fraction)) * info.durationSeconds();
		lastUpdateNs = System.nanoTime();
	}

	public boolean playing() {
		return playing;
	}

	public double progress() {
		double d = info.durationSeconds();
		return d <= 0 ? 0 : posSec / d;
	}

	public double positionSeconds() {
		return posSec;
	}

	public double durationSeconds() {
		return info.durationSeconds();
	}

	public int width() {
		return info.width();
	}

	public int height() {
		return info.height();
	}

	public boolean hasFrame() {
		return shown >= 0;
	}

	public Identifier texture() {
		return TEXTURE;
	}

	@Override
	public void close() {
		closed = true;
		Decoded d = ready.getAndSet(null);
		if (d != null) {
			d.image().close();
		}
		Minecraft.getInstance().getTextureManager().release(TEXTURE);
	}
}
