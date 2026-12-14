package com.cheatclip.replay;

import com.cheatclip.replay.ReplayData.*;

import java.util.*;

/**
 * The always-on rolling buffer behind replay clips. Everything here runs on the main (client tick) thread and costs
 * almost nothing: one small record per nearby entity per tick, plus one 16x16 block column scanned every other tick.
 * Pure Java; the part that reads the game lives in {@link McCapture}.
 */
public final class ReplayRecorder {
	private ReplayRecorder() {}

	/** Reads one column of the world. Returns false if that column is not loaded. cells[x + 16*(z + 16*yy)]. */
	public interface ColumnScanner {
		boolean scan(int cx, int cz, int minY, int h, byte[] cells, Palette palette);
	}

	/** rgb colour -> small index (0 is air). Overflow maps to a neutral grey so a pack with many colours cannot break it. */
	public static final class Palette {
		private final List<Integer> colours = new ArrayList<>(List.of(0));
		private final Map<Integer, Integer> index = new HashMap<>();

		public int of(int rgb) {
			rgb &= 0xFFFFFF;
			Integer i = index.get(rgb);
			if (i != null) {
				return i;
			}
			if (colours.size() >= 255) {
				return 254;
			}
			colours.add(rgb);
			index.put(rgb, colours.size() - 1);
			return colours.size() - 1;
		}

		int[] array() {
			int[] a = new int[colours.size()];
			for (int i = 0; i < a.length; i++) {
				a[i] = colours.get(i);
			}
			return a;
		}
	}

	public static final int COLUMN_BELOW = 20, COLUMN_H = 48;
	private static final int RESCAN_TICKS = 120;
	private static final int SCAN_RADIUS = 3;

	private static final ArrayDeque<Frame> FRAMES = new ArrayDeque<>();
	private static final ArrayList<Event> EVENTS = new ArrayList<>();
	private static final Map<Integer, Info> INFOS = new HashMap<>();
	private static final Map<Long, Column> COLUMNS = new HashMap<>();
	private static final Map<Long, Integer> SCANNED = new HashMap<>();
	private static Palette palette = new Palette();
	private static int tick;
	private static int capacityTicks = 35 * ReplayData.TPS;

	public static int tickNow() {
		return tick;
	}

	public static void clear() {
		FRAMES.clear();
		EVENTS.clear();
		INFOS.clear();
		COLUMNS.clear();
		SCANNED.clear();
		palette = new Palette();
		tick = 0;
	}

	public static boolean hasData() {
		return !FRAMES.isEmpty();
	}

	public static int bufferedTicks() {
		return FRAMES.size();
	}

	public static void setCapacitySeconds(int seconds) {
		capacityTicks = Math.max(10, seconds) * ReplayData.TPS;
	}

	public static void info(Info i) {
		INFOS.put(i.id(), i);
	}

	/** Called once per client tick with everything nearby. */
	public static void push(Ent[] ents) {
		tick++;
		FRAMES.addLast(new Frame(tick, ents));
		while (FRAMES.size() > capacityTicks) {
			FRAMES.removeFirst();
		}
		int oldest = FRAMES.peekFirst().tick();
		int drop = 0;
		while (drop < EVENTS.size() && EVENTS.get(drop).tick() < oldest) {
			drop++;
		}
		if (drop > 0) {
			EVENTS.subList(0, drop).clear();
		}
	}

	public static void event(int type, int a, int b, float val, String text) {
		if (FRAMES.isEmpty()) {
			return;
		}
		EVENTS.add(new Event(tick, type, a, b, val, text == null ? "" : text));
	}

	public static void hit(int attacker, int victim, double reach) {
		event(ReplayData.HIT, attacker, victim, (float) reach, "");
	}

	// ------------------------------------------------------------------ terrain

	/** Scan the most out-of-date nearby column (at most one per call). Returns true if a column was scanned. */
	public static boolean scanNext(ColumnScanner scanner, double px, double py, double pz) {
		int pcx = (int) Math.floor(px) >> 4, pcz = (int) Math.floor(pz) >> 4;
		long best = 0;
		double bestScore = -1;
		for (int dz = -SCAN_RADIUS; dz <= SCAN_RADIUS; dz++) {
			for (int dx = -SCAN_RADIUS; dx <= SCAN_RADIUS; dx++) {
				long key = key(pcx + dx, pcz + dz);
				Integer last = SCANNED.get(key);
				int age = last == null ? 100000 : tick - last;
				if (age < RESCAN_TICKS) {
					continue;
				}
				double score = age - (dx * dx + dz * dz) * 6.0; // stale first, nearer wins ties
				if (score > bestScore) {
					bestScore = score;
					best = key;
				}
			}
		}
		if (bestScore < 0) {
			return false;
		}
		int cx = (int) (best >> 32), cz = (int) best;
		SCANNED.put(best, tick);
		int minY = (int) Math.floor(py) - COLUMN_BELOW;
		byte[] cells = new byte[16 * 16 * COLUMN_H];
		if (!scanner.scan(cx, cz, minY, COLUMN_H, cells, palette)) {
			return false;
		}
		COLUMNS.put(best, new Column(cx, cz, minY, COLUMN_H, cells));
		return true;
	}

	private static long key(int cx, int cz) {
		return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
	}

	// ------------------------------------------------------------------ saving

	/**
	 * Copy the last {@code ticks} ticks into a clip. Frames, events and columns are immutable once recorded, so the
	 * result can be written on another thread.
	 */
	public static Clip snapshot(int ticks, String suspect, String summary) {
		if (FRAMES.isEmpty()) {
			return null;
		}
		Clip c = new Clip();
		c.suspect = suspect == null ? "" : suspect;
		c.summary = summary == null ? "" : summary;
		List<Frame> all = new ArrayList<>(FRAMES);
		int from = Math.max(0, all.size() - ticks);
		c.frames.addAll(all.subList(from, all.size()));
		c.firstTick = c.frames.get(0).tick();
		c.lastTick = c.frames.get(c.frames.size() - 1).tick();
		for (Event e : EVENTS) {
			if (e.tick() >= c.firstTick) {
				c.events.add(e);
			}
		}
		Set<Integer> seen = new HashSet<>();
		Set<Long> wanted = new HashSet<>();
		for (int i = 0; i < c.frames.size(); i++) {
			for (Ent e : c.frames.get(i).ents()) {
				seen.add(e.id());
				if (i % 10 == 0 && (e.has(ReplayData.ME) || e.id() >= 0)) {
					int cx = (int) Math.floor(e.x()) >> 4, cz = (int) Math.floor(e.z()) >> 4;
					for (int dz = -2; dz <= 2; dz++) {
						for (int dx = -2; dx <= 2; dx++) {
							wanted.add(key(cx + dx, cz + dz));
						}
					}
				}
			}
		}
		for (int id : seen) {
			Info inf = INFOS.get(id);
			if (inf != null) {
				c.infos.put(id, inf);
			}
		}
		for (long k : wanted) {
			Column col = COLUMNS.get(k);
			if (col != null && c.columns.size() < 220) {
				c.columns.add(col);
			}
		}
		c.palette = palette.array();
		return c;
	}
}
