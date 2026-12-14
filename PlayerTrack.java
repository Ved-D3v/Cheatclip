package com.cheatclip.detect;

import java.util.ArrayList;
import java.util.List;

/** Everything the engine remembers about one nearby player. Pure Java, no Minecraft types. */
final class PlayerTrack {
	static final int HISTORY = 24;

	record Event(long ns, Check check, double weight, String detail) {}

	record VictimHit(int id, double x, double y, double z, long ns) {}

	record EquipChange(long ns, Weapon weapon) {}

	final int id;
	String name = "?";
	float eyeH = 1.62f;

	// per-tick history, newest sample at index `head`
	private final double[] xs = new double[HISTORY];
	private final double[] ys = new double[HISTORY];
	private final double[] zs = new double[HISTORY];
	private final float[] yaws = new float[HISTORY];
	private final float[] pitches = new float[HISTORY];
	private final boolean[] grounds = new boolean[HISTORY];
	private int head = -1;
	int samples;

	// flick-and-return pattern (silent-rotation aura tell)
	boolean flickPending;
	long flickNs;
	float flickYaw;

	// state used by several checks
	long lastHurtNs;
	long lastSwingNs;
	// constant-aim-height tell: height fraction (0..1) where the crosshair crossed the body axis on recent hits
	final double[] fr = new double[6];
	int frN;
	// proportional-turn (smoothed aimbot) tell
	int propRun;
	double propLastRatio = Double.NaN;
	int propEpisodes;
	long propFirstNs;
	// totem re-equip gaps (ms) for the consistency check
	final long[] totemGaps = new long[5];
	int totemGapN;
	int lastHurtTime;
	// fixed-aim-point tell: was the crosshair on one exact body point (centre / 65% height) on recent hits
	final boolean[] lock = new boolean[8];
	int lockCount;
	// pending post-hit checks (swap sandwich, axe -> mace follow-up)
	long postHitNs;
	Weapon postWeapon = Weapon.NONE;
	boolean postSwapBefore;
	double postFall;
	int airTicks;
	int speedStreak;
	long cooldownBlinkNs;
	long cooldownFlyNs;
	long cooldownClickNs;

	// totem
	long popNs;
	boolean offhandTotem;

	// weapons: timeline of main-hand changes, so a hit can be matched with the weapon held when it landed
	Weapon main = Weapon.NONE;
	Weapon baseWeapon = Weapon.NONE;
	final List<EquipChange> equip = new ArrayList<>();
	Weapon lastHitWeapon = Weapon.NONE;
	long lastHitNs;

	// swings
	final long[] swings = new long[32];
	int swingHead;

	// per-hit aim samples: 0 = tracking, 1 = fresh entry / hitbox edge, 2 = crosshair off target
	final int[] aim = new int[8];
	int aimCount;

	// per-hit reach samples: true = even the most generous estimate is beyond vanilla range
	final boolean[] far = new boolean[10];
	int farCount;

	// mini-hop criticals
	double groundY;
	final boolean[] mini = new boolean[6];
	int miniCount;
	// hit rhythm: intervals (ticks) between consecutive hits
	final double[] hitIv = new double[8];
	int hitIvCount;
	// movement checks
	int useTicks;
	final long[] stepNs = new long[3];
	int stepN;
	long cooldownStepNs;
	long cooldownNoSlowNs;
	long cooldownStrafeNs;
	int strafeStreak;
	// reach edge: hits that were within 0.12 blocks of the (best-case) vanilla limit
	final boolean[] edge = new boolean[20];
	int edgeCount;

	// anti-knockback: my hits on this player and whether they moved afterwards
	boolean kbPending;
	long kbNs;
	double kbX;
	double kbUx;
	double kbUz;
	double kbV0;
	double kbZ;
	final boolean[] kbZero = new boolean[6];
	int kbCount;

	final List<VictimHit> victims = new ArrayList<>();
	final List<Event> events = new ArrayList<>();
	long lastClipNs;

	PlayerTrack(int id) {
		this.id = id;
	}

	static float wrap(float d) {
		d = d % 360f;
		if (d >= 180f) {
			d -= 360f;
		}
		if (d < -180f) {
			d += 360f;
		}
		return d;
	}

	// ------------------------------------------------------------------ history

	void push(double x, double y, double z, float yaw, float pitch, boolean ground) {
		head = (head + 1) % HISTORY;
		xs[head] = x;
		ys[head] = y;
		zs[head] = z;
		yaws[head] = yaw;
		pitches[head] = pitch;
		grounds[head] = ground;
		if (samples < HISTORY) {
			samples++;
		}
	}

	void clearHistory() {
		samples = 0;
		head = -1;
	}

	private int idx(int back) {
		back = Math.max(0, Math.min(back, Math.max(0, samples - 1)));
		return ((head - back) % HISTORY + HISTORY) % HISTORY;
	}

	double x(int back) {
		return xs[idx(back)];
	}

	double y(int back) {
		return ys[idx(back)];
	}

	double z(int back) {
		return zs[idx(back)];
	}

	float yaw(int back) {
		return yaws[idx(back)];
	}

	float pitch(int back) {
		return pitches[idx(back)];
	}

	boolean ground(int back) {
		return grounds[idx(back)];
	}

	/** Horizontal distance between the sample `a` ticks ago and `b` ticks ago. */
	double horiz(int a, int b) {
		return Math.hypot(x(a) - x(b), z(a) - z(b));
	}

	float yawVel() {
		return samples >= 2 ? wrap(yaw(0) - yaw(1)) : 0f;
	}

	float pitchVel() {
		return samples >= 2 ? pitch(0) - pitch(1) : 0f;
	}

	/** Total absolute yaw change over `ticks` ticks, counting back from `from` ticks ago. */
	float yawTravel(int from, int ticks) {
		float sum = 0;
		for (int i = from; i < from + ticks && i + 1 < samples; i++) {
			sum += Math.abs(wrap(yaw(i) - yaw(i + 1)));
		}
		return sum;
	}

	int groundTicks(int n) {
		int c = 0;
		int m = Math.min(n, samples);
		for (int i = 0; i < m; i++) {
			if (ground(i)) {
				c++;
			}
		}
		return c;
	}

	/** How far this player has dropped from its highest point over the last `ticks` samples. */
	double fallBlocks(int ticks) {
		if (samples < 2) {
			return 0;
		}
		double max = y(0);
		int n = Math.min(ticks, samples - 1);
		for (int i = 1; i <= n; i++) {
			max = Math.max(max, y(i));
		}
		return max - y(0);
	}

	// ------------------------------------------------------------------ swings

	void addSwing(long ns) {
		swingHead = (swingHead + 1) % swings.length;
		swings[swingHead] = ns;
		lastSwingNs = ns;
	}

	void addFrac(double f) {
		System.arraycopy(fr, 1, fr, 0, fr.length - 1);
		fr[fr.length - 1] = f;
		frN = Math.min(fr.length, frN + 1);
	}

	void addTotemGap(long ms) {
		System.arraycopy(totemGaps, 1, totemGaps, 0, totemGaps.length - 1);
		totemGaps[totemGaps.length - 1] = ms;
		totemGapN = Math.min(totemGaps.length, totemGapN + 1);
	}

	/** Weapon held just before the latest main-hand change that is at or before hitNs, with how long it was held (ns). */
	EquipChange changeAtOrBefore(long hitNs, int skip) {
		int seen = 0;
		for (int i = equip.size() - 1; i >= 0; i--) {
			EquipChange c = equip.get(i);
			if (c.ns() <= hitNs + 8_000_000L) {
				if (seen == skip) {
					return c;
				}
				seen++;
			}
		}
		return null;
	}

	void addLock(boolean v) {
		System.arraycopy(lock, 1, lock, 0, lock.length - 1);
		lock[lock.length - 1] = v;
		lockCount = Math.min(lock.length, lockCount + 1);
	}

	int lockTrue(int n) {
		int c = 0;
		for (int i = lock.length - n; i < lock.length; i++) {
			if (lock[i]) {
				c++;
			}
		}
		return c;
	}

	/** First main-hand change strictly after the given time (plus 8 ms slack), or null. */
	EquipChange equipAfter(long ns) {
		for (EquipChange c : equip) {
			if (c.ns() > ns + 8_000_000L) {
				return c;
			}
		}
		return null;
	}

	int swingsWithin(long nowNs, long windowNs) {
		int c = 0;
		for (long s : swings) {
			if (s != 0 && nowNs - s <= windowNs) {
				c++;
			}
		}
		return c;
	}

	// ------------------------------------------------------------------ weapons

	/**
	 * The weapon held when a hit at hitNs landed. A hit's damage packet arrives just before the equipment
	 * update from the same server tick, so changes up to 8 ms after the hit still count as "before" it.
	 */
	Weapon weaponAt(long hitNs) {
		for (int i = equip.size() - 1; i >= 0; i--) {
			EquipChange c = equip.get(i);
			if (c.ns() <= hitNs + 8_000_000L) {
				return c.weapon();
			}
		}
		return baseWeapon;
	}

	/** Timestamp of the main-hand change that produced weaponAt(hitNs), or 0 if none in the timeline. */
	long swapNsFor(long hitNs) {
		for (int i = equip.size() - 1; i >= 0; i--) {
			EquipChange c = equip.get(i);
			if (c.ns() <= hitNs + 8_000_000L) {
				return c.ns();
			}
		}
		return 0;
	}

	// ------------------------------------------------------------------ rings

	void addAim(int v) {
		System.arraycopy(aim, 1, aim, 0, aim.length - 1);
		aim[aim.length - 1] = v;
		if (aimCount < aim.length) {
			aimCount++;
		}
	}

	/** Count of the newest `n` aim samples equal to `value` (only meaningful once aimCount >= n). */
	int aimCountOf(int value, int n) {
		int c = 0;
		for (int i = aim.length - n; i < aim.length; i++) {
			if (aim[i] == value) {
				c++;
			}
		}
		return c;
	}

	void addFar(boolean v) {
		System.arraycopy(far, 1, far, 0, far.length - 1);
		far[far.length - 1] = v;
		if (farCount < far.length) {
			farCount++;
		}
	}

	int farTrue() {
		int c = 0;
		for (boolean b : far) {
			if (b) {
				c++;
			}
		}
		return c;
	}

	void addKb(boolean zero) {
		System.arraycopy(kbZero, 1, kbZero, 0, kbZero.length - 1);
		kbZero[kbZero.length - 1] = zero;
		if (kbCount < kbZero.length) {
			kbCount++;
		}
	}

	int kbZeroCount() {
		int c = 0;
		for (boolean b : kbZero) {
			if (b) {
				c++;
			}
		}
		return c;
	}

	void addEdge(boolean b) {
		System.arraycopy(edge, 1, edge, 0, edge.length - 1);
		edge[edge.length - 1] = b;
		if (edgeCount < edge.length) {
			edgeCount++;
		}
	}

	int edgeTrue() {
		int c = 0;
		for (boolean b : edge) {
			if (b) {
				c++;
			}
		}
		return c;
	}

	void addHitInterval(double ticks) {
		System.arraycopy(hitIv, 1, hitIv, 0, hitIv.length - 1);
		hitIv[hitIv.length - 1] = ticks;
		if (hitIvCount < hitIv.length) {
			hitIvCount++;
		}
	}

	double hitIvStdDev() {
		double m = 0;
		for (double v : hitIv) {
			m += v;
		}
		m /= hitIv.length;
		double s = 0;
		for (double v : hitIv) {
			s += (v - m) * (v - m);
		}
		return Math.sqrt(s / hitIv.length);
	}

	void addMini(boolean b) {
		System.arraycopy(mini, 1, mini, 0, mini.length - 1);
		mini[mini.length - 1] = b;
		if (miniCount < mini.length) {
			miniCount++;
		}
	}

	int miniTrue() {
		int c = 0;
		for (boolean b : mini) {
			if (b) {
				c++;
			}
		}
		return c;
	}
}
