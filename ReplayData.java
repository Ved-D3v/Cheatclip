package com.cheatclip.replay;

import java.io.*;
import java.util.*;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * A replay clip: what the world looked like (coarse blocks), where every nearby living entity was on every client
 * tick (20 per second), and a few timestamped events (hits with their reach, flags, totem pops, deaths).
 * Pure Java - no Minecraft classes - so it can be written, read and rendered anywhere (and tested offline).
 */
public final class ReplayData {
	private ReplayData() {}

	public static final int VERSION = 1;
	public static final int TPS = 20;

	// entity flag bits
	public static final int SNEAK = 1, SPRINT = 2, SWIM = 4, GLIDE = 8, SWING = 16, HURT = 32, BLOCK = 64,
		USING = 128, GROUND = 256, DEAD = 512, ME = 1024;

	// event types
	public static final int HIT = 1, FLAG = 2, POP = 3, DEATH = 4;

	public record Info(int id, String name, String type, float w, float h) {}

	public record Ent(int id, float x, float y, float z, float yaw, float head, float pitch, int flags, float hp, String item) {
		public boolean has(int bit) {
			return (flags & bit) != 0;
		}
	}

	public record Frame(int tick, Ent[] ents) {}

	/** a = actor entity id (attacker / flagged player / popper), b = other id (victim) or -1, val = reach in blocks for hits. */
	public record Event(int tick, int type, int a, int b, float val, String text) {}

	/** One 16x16 column of coarse blocks: cells[x + 16 * (z + 16 * yy)] = palette index (0 = air). */
	public record Column(int cx, int cz, int minY, int h, byte[] cells) {
		public int at(int lx, int y, int lz) {
			int yy = y - minY;
			if (yy < 0 || yy >= h) {
				return 0;
			}
			return cells[lx + 16 * (lz + 16 * yy)] & 0xFF;
		}
	}

	public static final class Clip {
		public String suspect = "";
		public String summary = "";
		public int firstTick, lastTick;
		public int[] palette = new int[1]; // palette[0] unused (air)
		public final Map<Integer, Info> infos = new LinkedHashMap<>();
		public final List<Frame> frames = new ArrayList<>();
		public final List<Event> events = new ArrayList<>();
		public final List<Column> columns = new ArrayList<>();

		public int ticks() {
			return frames.size();
		}

		public double seconds() {
			return frames.size() / (double) TPS;
		}

		public String nameOf(int id) {
			Info i = infos.get(id);
			return i == null ? "#" + id : i.name();
		}

		/** Id of the entity named like the suspect, or -1. */
		public int suspectId() {
			for (Info i : infos.values()) {
				if (i.name().equalsIgnoreCase(suspect)) {
					return i.id();
				}
			}
			return -1;
		}

		/** Id of the recording player (flag ME in any frame), or -1. */
		public int meId() {
			for (Frame f : frames) {
				for (Ent e : f.ents()) {
					if (e.has(ME)) {
						return e.id();
					}
				}
			}
			return -1;
		}
	}

	// ------------------------------------------------------------------ file format

	public static void write(OutputStream raw, Clip c) throws IOException {
		DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
			new DeflaterOutputStream(raw, new Deflater(6)), 1 << 16));
		out.writeInt(0x43435250); // "CCRP"
		out.writeInt(VERSION);
		out.writeUTF(c.suspect);
		out.writeUTF(c.summary);
		out.writeInt(c.firstTick);
		out.writeInt(c.lastTick);
		out.writeInt(c.palette.length);
		for (int p : c.palette) {
			out.writeInt(p);
		}
		out.writeInt(c.infos.size());
		for (Info i : c.infos.values()) {
			out.writeInt(i.id());
			out.writeUTF(i.name());
			out.writeUTF(i.type());
			out.writeFloat(i.w());
			out.writeFloat(i.h());
		}
		// item strings are stored once
		List<String> items = new ArrayList<>();
		Map<String, Integer> itemIdx = new HashMap<>();
		items.add("");
		itemIdx.put("", 0);
		for (Frame f : c.frames) {
			for (Ent e : f.ents()) {
				String it = e.item() == null ? "" : e.item();
				if (!itemIdx.containsKey(it)) {
					itemIdx.put(it, items.size());
					items.add(it);
				}
			}
		}
		out.writeInt(items.size());
		for (String s : items) {
			out.writeUTF(s);
		}
		out.writeInt(c.frames.size());
		for (Frame f : c.frames) {
			out.writeInt(f.tick());
			out.writeShort(f.ents().length);
			for (Ent e : f.ents()) {
				out.writeInt(e.id());
				out.writeFloat(e.x());
				out.writeFloat(e.y());
				out.writeFloat(e.z());
				out.writeFloat(e.yaw());
				out.writeFloat(e.head());
				out.writeFloat(e.pitch());
				out.writeShort(e.flags());
				out.writeFloat(e.hp());
				out.writeShort(itemIdx.get(e.item() == null ? "" : e.item()));
			}
		}
		out.writeInt(c.events.size());
		for (Event e : c.events) {
			out.writeInt(e.tick());
			out.writeByte(e.type());
			out.writeInt(e.a());
			out.writeInt(e.b());
			out.writeFloat(e.val());
			out.writeUTF(e.text() == null ? "" : e.text());
		}
		out.writeInt(c.columns.size());
		for (Column col : c.columns) {
			out.writeInt(col.cx());
			out.writeInt(col.cz());
			out.writeInt(col.minY());
			out.writeInt(col.h());
			out.write(col.cells());
		}
		out.flush();
		out.close();
	}

	public static Clip read(InputStream raw) throws IOException {
		DataInputStream in = new DataInputStream(new BufferedInputStream(new InflaterInputStream(raw), 1 << 16));
		if (in.readInt() != 0x43435250) {
			throw new IOException("not a CheatClip replay");
		}
		int ver = in.readInt();
		if (ver != VERSION) {
			throw new IOException("unsupported replay version " + ver);
		}
		Clip c = new Clip();
		c.suspect = in.readUTF();
		c.summary = in.readUTF();
		c.firstTick = in.readInt();
		c.lastTick = in.readInt();
		c.palette = new int[in.readInt()];
		for (int i = 0; i < c.palette.length; i++) {
			c.palette[i] = in.readInt();
		}
		int n = in.readInt();
		for (int i = 0; i < n; i++) {
			int id = in.readInt();
			c.infos.put(id, new Info(id, in.readUTF(), in.readUTF(), in.readFloat(), in.readFloat()));
		}
		String[] items = new String[in.readInt()];
		for (int i = 0; i < items.length; i++) {
			items[i] = in.readUTF();
		}
		n = in.readInt();
		for (int i = 0; i < n; i++) {
			int tick = in.readInt();
			Ent[] es = new Ent[in.readUnsignedShort()];
			for (int k = 0; k < es.length; k++) {
				es[k] = new Ent(in.readInt(), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(),
					in.readFloat(), in.readUnsignedShort(), in.readFloat(), items[in.readUnsignedShort()]);
			}
			c.frames.add(new Frame(tick, es));
		}
		n = in.readInt();
		for (int i = 0; i < n; i++) {
			c.events.add(new Event(in.readInt(), in.readByte(), in.readInt(), in.readInt(), in.readFloat(), in.readUTF()));
		}
		n = in.readInt();
		for (int i = 0; i < n; i++) {
			int cx = in.readInt(), cz = in.readInt(), minY = in.readInt(), h = in.readInt();
			byte[] cells = new byte[16 * 16 * h];
			in.readFully(cells);
			c.columns.add(new Column(cx, cz, minY, h, cells));
		}
		return c;
	}

	/** Closest distance from a point (the attacker's eyes) to an entity's hitbox: what "reach" means in the game. */
	public static double reach(double ex, double ey, double ez, double vx, double vy, double vz, double w, double h) {
		double dx = Math.max(Math.max(vx - w / 2 - ex, 0), ex - (vx + w / 2));
		double dy = Math.max(Math.max(vy - ey, 0), ey - (vy + h));
		double dz = Math.max(Math.max(vz - w / 2 - ez, 0), ez - (vz + w / 2));
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}
}
