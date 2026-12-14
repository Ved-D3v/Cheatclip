package com.cheatclip.clip;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal MJPEG-in-AVI writer and reader. No Minecraft dependencies.
 * <p>
 * The file layout is fixed so the reader can use known offsets for the header values:
 * RIFF(12) + hdrl LIST(200) + movi LIST header(12) = 224 bytes, then the frame chunks and idx1.
 * Plays in VLC, mpv, ffmpeg and most editors.
 */
public final class Avi {
	private Avi() {}

	public record Info(int width, int height, double fps, int[] offsets, int[] lengths) {
		public int frames() {
			return offsets.length;
		}

		public double durationSeconds() {
			return fps <= 0 ? 0 : frames() / fps;
		}
	}

	static int cc(String s) {
		return (s.charAt(0)) | (s.charAt(1) << 8) | (s.charAt(2) << 16) | (s.charAt(3) << 24);
	}

	public static void write(Path out, List<Frame> frames, double fps) throws IOException {
		int n = frames.size();
		if (n == 0) {
			throw new IOException("no frames to write");
		}
		if (fps < 0.1) {
			fps = 1;
		}
		int w = frames.get(0).w();
		int h = frames.get(0).h();

		int maxFrame = 0;
		long moviData = 4; // the 'movi' fourcc
		for (Frame f : frames) {
			int len = f.jpeg().length;
			maxFrame = Math.max(maxFrame, len);
			moviData += 8 + ((len + 1) & ~1);
		}
		long idxData = 16L * n;
		long riffSize = 4 + 200 + (8 + moviData) + (8 + idxData);
		if (riffSize > 0x7FFFFFFFL) {
			throw new IOException("clip too large for AVI");
		}

		int scale = 1000;
		int rate = (int) Math.round(fps * 1000.0);
		int usPerFrame = (int) Math.round(1_000_000.0 / fps);

		ByteBuffer b = ByteBuffer.allocate(224).order(ByteOrder.LITTLE_ENDIAN);
		b.putInt(cc("RIFF")).putInt((int) riffSize).putInt(cc("AVI "));

		// hdrl LIST: 4 + (8+56) + (8+116) = 192 data bytes
		b.putInt(cc("LIST")).putInt(192).putInt(cc("hdrl"));

		// avih (56 bytes)
		b.putInt(cc("avih")).putInt(56);
		b.putInt(usPerFrame);
		b.putInt((int) Math.min(Integer.MAX_VALUE, (long) (maxFrame * fps)));
		b.putInt(0);
		b.putInt(0x10); // AVIF_HASINDEX
		b.putInt(n);
		b.putInt(0);
		b.putInt(1);
		b.putInt(maxFrame);
		b.putInt(w);
		b.putInt(h);
		b.putInt(0).putInt(0).putInt(0).putInt(0);

		// strl LIST: 4 + (8+56) + (8+40) = 116 data bytes
		b.putInt(cc("LIST")).putInt(116).putInt(cc("strl"));

		// strh (56 bytes)
		b.putInt(cc("strh")).putInt(56);
		b.putInt(cc("vids"));
		b.putInt(cc("MJPG"));
		b.putInt(0);
		b.putShort((short) 0);
		b.putShort((short) 0);
		b.putInt(0);
		b.putInt(scale);
		b.putInt(rate);
		b.putInt(0);
		b.putInt(n);
		b.putInt(maxFrame);
		b.putInt(-1);
		b.putInt(0);
		b.putShort((short) 0).putShort((short) 0).putShort((short) w).putShort((short) h);

		// strf: BITMAPINFOHEADER (40 bytes)
		b.putInt(cc("strf")).putInt(40);
		b.putInt(40);
		b.putInt(w);
		b.putInt(h);
		b.putShort((short) 1);
		b.putShort((short) 24);
		b.putInt(cc("MJPG"));
		b.putInt(w * h * 3);
		b.putInt(0).putInt(0).putInt(0).putInt(0);

		// movi LIST header
		b.putInt(cc("LIST")).putInt((int) moviData).putInt(cc("movi"));

		try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(out), 1 << 16)) {
			os.write(b.array());

			ByteBuffer chunk = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
			for (Frame f : frames) {
				chunk.clear();
				chunk.putInt(cc("00dc")).putInt(f.jpeg().length);
				os.write(chunk.array());
				os.write(f.jpeg());
				if ((f.jpeg().length & 1) != 0) {
					os.write(0);
				}
			}

			ByteBuffer idx = ByteBuffer.allocate(8 + 16 * n).order(ByteOrder.LITTLE_ENDIAN);
			idx.putInt(cc("idx1")).putInt((int) idxData);
			int offset = 4; // relative to the 'movi' fourcc
			for (Frame f : frames) {
				idx.putInt(cc("00dc")).putInt(0x10).putInt(offset).putInt(f.jpeg().length);
				offset += 8 + ((f.jpeg().length + 1) & ~1);
			}
			os.write(idx.array());
		}
	}

	/** Parse a file written by {@link #write}. Throws if it is not one of ours. */
	public static Info parse(byte[] data) throws IOException {
		if (data.length < 224) {
			throw new IOException("file too small");
		}
		ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		if (bb.getInt(0) != cc("RIFF") || bb.getInt(8) != cc("AVI ")) {
			throw new IOException("not an AVI file");
		}
		int width = bb.getInt(64);
		int height = bb.getInt(68);
		int scale = bb.getInt(128);
		int rate = bb.getInt(132);
		double fps = scale == 0 ? 0 : rate / (double) scale;

		List<int[]> list = new ArrayList<>();
		long pos = 12;
		while (pos + 8 <= data.length) {
			int id = bb.getInt((int) pos);
			long size = bb.getInt((int) pos + 4) & 0xFFFFFFFFL;
			if (id == cc("LIST") && pos + 12 <= data.length && bb.getInt((int) pos + 8) == cc("movi")) {
				long p = pos + 12;
				long end = Math.min(data.length, pos + 8 + size);
				while (p + 8 <= end) {
					int cid = bb.getInt((int) p);
					long csz = bb.getInt((int) p + 4) & 0xFFFFFFFFL;
					if (cid == cc("00dc") && p + 8 + csz <= data.length) {
						list.add(new int[] {(int) (p + 8), (int) csz});
					}
					p += 8 + ((csz + 1) & ~1L);
				}
			}
			pos += 8 + ((size + 1) & ~1L);
		}
		int[] offs = new int[list.size()];
		int[] lens = new int[list.size()];
		for (int i = 0; i < offs.length; i++) {
			offs[i] = list.get(i)[0];
			lens[i] = list.get(i)[1];
		}
		return new Info(width, height, fps, offs, lens);
	}
}
