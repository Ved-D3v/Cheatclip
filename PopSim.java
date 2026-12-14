import com.cheatclip.config.CheatConfig;
import com.cheatclip.detect.Engine;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * Population simulator: runs many randomised fights (legit players of different skill and ping, and modelled
 * cheat clients built from the surveyed source code) through the real Engine and reports catch / false-flag rates.
 * Everything here is a MODEL. It measures the detector against the surveyed behaviours, it is not real gameplay.
 */
public class PopSim {
	static final int TICKS = 1200; // 60 s
	static int YA = -1;

	// ------------------------------------------------------------------ result bookkeeping
	static class Res {
		int clipTick = -1;
		int raw;
		Map<String, Integer> checks = new TreeMap<>();
		List<String> lines = new ArrayList<>();
	}

	static void harvest(Res res, int tk, int[] seen) {
		if (Engine.CLIPS > 0 && res.clipTick < 0) res.clipTick = tk;
		List<String> ms = SimTest.me.messages;
		for (; seen[0] < ms.size(); seen[0]++) {
			String m = ms.get(seen[0]);
			if (m.startsWith("[CC debug]")) {
				res.raw++;
				int plus = m.indexOf(" +");
				String head = m.substring(11, plus);
				int sp = head.indexOf(' ');
				String label = head.substring(sp + 1);
				res.checks.merge(label, 1, Integer::sum);
				if (res.lines.size() < 60) res.lines.add("T" + tk + " " + m);
			}
		}
	}

	// ------------------------------------------------------------------ geometry helpers
	static double wrap(double d) { d %= 360; if (d >= 180) d -= 360; if (d < -180) d += 360; return d; }

	/** distance along the look ray at which it enters the victim's box, or -1 */
	static double ray(double ex, double ey, double ez, double yaw, double pitch, double bx, double bz, double expand) {
		double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
		double dx = -Math.sin(yr) * Math.cos(pr), dy = -Math.sin(pr), dz = Math.cos(yr) * Math.cos(pr);
		double[] lo = {bx - 0.3 - expand, -expand, bz - 0.3 - expand}, hi = {bx + 0.3 + expand, 1.8 + expand, bz + 0.3 + expand};
		double[] o = {ex, ey, ez}, d = {dx, dy, dz};
		double tmin = 0, tmax = 1e9;
		for (int i = 0; i < 3; i++) {
			if (Math.abs(d[i]) < 1e-9) { if (o[i] < lo[i] || o[i] > hi[i]) return -1; continue; }
			double t1 = (lo[i] - o[i]) / d[i], t2 = (hi[i] - o[i]) / d[i];
			if (t1 > t2) { double s = t1; t1 = t2; t2 = s; }
			tmin = Math.max(tmin, t1); tmax = Math.min(tmax, t2);
			if (tmin > tmax) return -1;
		}
		return tmin;
	}

	static double yawTo(double dx, double dz) { return -Math.toDegrees(Math.atan2(dx, dz)); }
	static double pitchTo(double dx, double dy, double dz) { return -Math.toDegrees(Math.asin(dy / Math.sqrt(dx * dx + dy * dy + dz * dz))); }

	// ------------------------------------------------------------------ melee fighter model
	static class M {
		String name;
		double reachVanilla = 3.0;   // eye -> hitbox distance the server accepts
		double reachCheat = 3.0;     // what this fighter can actually hit from
		boolean ignoreRay;           // aura: attack lands whatever the crosshair does
		double expand;               // hitbox expansion (Meteor Hitboxes)
		double aimFrac = -1;         // fixed aim height (0..1 of body); <0 human
		double aimLo = -1, aimHi = -1; // random-centre range per tick
		double noise = 2.5;          // per-tick aim noise (deg)
		double kb = 0.45;            // human tracking gain
		double kSmooth = 1.0;        // cheat smoothing (1 = snap)
		int silent;                  // 0 always rotate, 1 flick on attack tick (base aims at target), 2 flick (base looks elsewhere)
		int lag = 2;                 // human sees the target this many ticks late
		int hitMin = 11, hitMax = 15;
		double hitJitter;            // gaussian ticks of cadence jitter (tick randomisation)
		double sloppy;               // chance of a flick-off-target episode (human)
		int ping = 60; double netJitter = 0.04;
		double radMean = 2.8, radAmp = 0.9;
		double cps = 7;              // filler swings per second (clicks that do no damage)
		double miniHop;              // chance per hit the attacker does a 0.25 mini-hop (MiniJump / hop crits)
		double jumpCrit;             // chance per hit of a jump-crit approach
		double triggerBot;           // 1 => attack exactly when ray first touches the box, cooldown exact
		double aimAssist;            // extra pull toward target (0..1) layered on a human
		boolean closest;             // aim at the nearest point of the hitbox from the eye (125 of 223 surveyed clients have this)
		double failSwing;            // chance an aura 'attack' becomes a swing that misses on purpose (hit-chance / FailSwing)
		boolean sprintTapChase;      // closes distance quickly just before hits
		String weapon = "diamond_sword";
	}

	static Res melee(M m, long seed) throws Exception {
		Random r = new Random(seed);
		SimTest.setup(); if (FORCE_CONFIRM) CheatConfig.get().confirmWithPingTps = true;
		AbstractClientPlayer a = SimTest.mk(2, "X");
		SimTest.equip(2, m.weapon);
		int myPing = 30 + r.nextInt(120);
		Res res = new Res(); int[] seen = {0};
		SimTest.conn.infos.get(SimTest.me.uuid).latency = myPing;
		int U = myPing / 100;
		int baseD = 1 + (int) Math.round(m.ping / 60.0);

		// my path (I strafe a little and walk back and forth)
		double mph = r.nextDouble() * 6.28, mph2 = r.nextDouble() * 6.28, mAmp = 0.4 + 0.8 * r.nextDouble();
		double w1 = 0.05 + 0.07 * r.nextDouble(), w2 = 0.03 + 0.05 * r.nextDouble();
		double ph = r.nextDouble() * 6.28, ph2 = r.nextDouble() * 6.28;
		double[] mx = new double[TICKS + 20], mz = new double[TICKS + 20];
		for (int t = 0; t < mx.length; t++) { mx[t] = mAmp * Math.sin(t * 0.045 + mph); mz[t] = 0.7 * mAmp * Math.sin(t * 0.031 + mph2); }

		double yaw = 0, pitch = 0, baseYaw = 0, basePitch = 0, frac = 0.7;
		double lookOff = 60 * (r.nextBoolean() ? 1 : -1);
		double ax = 0, az = 3; double ay = 0;
		int sDone = -1; int nextAttack = 14 + r.nextInt(8); int flickLeft = 0; double flickYaw = 0, flickPitch = 0;
		int critJit = 0; int jumpLeft = -1; double jy = 0, jvy = 0;
		double nextFiller = r.nextDouble() * 6;
		double[] dispX = new double[TICKS + 20], dispZ = new double[TICKS + 20], dispY = new double[TICKS + 20];
		double[] dispYaw = new double[TICKS + 20], dispPitch = new double[TICKS + 20];
		boolean wasOn = false;

		for (int T = 0; T < TICKS; T++) {
			int D = baseD + (r.nextDouble() < m.netJitter ? 1 : 0) + (r.nextDouble() < m.netJitter / 2 ? 1 : 0);
			int sTarget = T - D;
			List<Runnable> events = new ArrayList<>();
			while (sDone < sTarget) {
				int s = ++sDone;
				if (s < 0) continue;
				// attacker true position: circle around me
				double ang = ph + s * w1;
				double rad = m.radMean + m.radAmp * Math.sin(s * w2 + ph2);
				if (m.sprintTapChase) rad -= 0.35 * Math.max(0, Math.sin(s * 0.19));
				ax = mx[s] + rad * Math.sin(ang); az = mz[s] + rad * Math.cos(ang);
				// jump crits are timed so that the next attack lands on the way down
				if (jumpLeft < 0 && m.jumpCrit > 0 && s == nextAttack - (8 + critJit) && r.nextDouble() < m.jumpCrit) { jumpLeft = 16; jvy = 0.42; critJit = r.nextInt(5); }
				if (jumpLeft < 0 && m.miniHop > 0 && s == nextAttack - 4 - (r.nextDouble() < 0.3 ? 1 : 0) && r.nextDouble() < m.miniHop) { jumpLeft = 12; jvy = 0.25; }
				if (jumpLeft >= 0) { jvy -= 0.08; jvy *= 0.98; jy = Math.max(0, jy + jvy); jumpLeft--; if (jy <= 0 && jvy < 0) { jumpLeft = -1; jy = 0; } }
				ay = jy;

				// human aim model: want = my position `lag` ticks ago
				int ls = Math.max(0, s - m.lag);
				double ex = ax, ey = ay + 1.62, ez = az;
				double fr;
				if (m.aimFrac >= 0) fr = m.aimFrac;
				else if (m.aimLo >= 0) fr = m.aimLo + (m.aimHi - m.aimLo) * r.nextDouble();
				else { frac += 0.12 * (0.72 - frac) + r.nextGaussian() * 0.08; frac = Math.max(0.25, Math.min(1.0, frac)); fr = frac; }
				double tx = mx[ls], tz = mz[ls], ty = fr * 1.8;
				if (m.closest) { tx = Math.max(mx[ls] - 0.3, Math.min(mx[ls] + 0.3, ex)); tz = Math.max(mz[ls] - 0.3, Math.min(mz[ls] + 0.3, ez)); ty = Math.max(0, Math.min(1.8, ey)); }
				double wy = yawTo(tx - ex, tz - ez), wp = pitchTo(tx - ex, ty - ey, tz - ez);
				boolean cheat = m.aimFrac >= 0 || m.aimLo >= 0;
				double k;
				if (cheat) k = m.kSmooth;
				else {
					k = Math.max(0.04, Math.min(1.0, m.kb * Math.exp(0.55 * r.nextGaussian())));
					if (m.aimAssist > 0) k = Math.min(1.0, k + m.aimAssist);
				}
				yaw += k * wrap(wy - yaw) + r.nextGaussian() * m.noise;
				pitch += k * (wp - pitch) + r.nextGaussian() * m.noise;
				if (!cheat && m.sloppy > 0) {
					if (flickLeft > 0) { flickLeft--; yaw += flickYaw / 4.0; pitch += flickPitch / 4.0; }
					else if (r.nextDouble() < m.sloppy / 8.0) { flickLeft = 4 + r.nextInt(3); flickYaw = (10 + 15 * r.nextDouble()) * (r.nextBoolean() ? 1 : -1); flickPitch = r.nextGaussian() * 6; }
				}
				// silent aura: the fake rotation only exists on the attack tick, the player's real look is elsewhere
				if (m.silent == 2) { baseYaw += r.nextGaussian() * 4; basePitch += r.nextGaussian() * 2; }
				double shownYaw = yaw, shownPitch = pitch;
				if (m.silent == 2) { shownYaw = wy + lookOff + baseYaw; shownPitch = basePitch + 5; }

				// attack decision
				boolean attack = s >= nextAttack;
				double gx = mx[Math.max(0, s - U)], gz = mz[Math.max(0, s - U)];
				boolean lands = false; boolean swing = false;
				if (attack) {
					double fyaw = yaw, fpitch = pitch;
					if (m.silent > 0) {
						double fy2 = m.aimFrac >= 0 ? m.aimFrac * 1.8 : (m.aimLo + (m.aimHi - m.aimLo) * r.nextDouble()) * 1.8;
						double cx = gx, cz = gz;
						if (m.closest) { cx = Math.max(gx - 0.3, Math.min(gx + 0.3, ex)); cz = Math.max(gz - 0.3, Math.min(gz + 0.3, ez)); fy2 = Math.max(0, Math.min(1.8, ey)); }
						fyaw = yawTo(cx - ex, cz - ez) + r.nextGaussian() * m.noise * 0.3;
						fpitch = pitchTo(cx - ex, fy2 - ey, cz - ez) + r.nextGaussian() * m.noise * 0.3;
						shownYaw = fyaw; shownPitch = fpitch;
					}
					double t = ray(ex, ey, ez, fyaw, fpitch, gx, gz, m.expand);
					double centre = Math.hypot(gx - ex, gz - ez);
					boolean inReach = (m.ignoreRay ? Math.max(0, centre - 0.3) <= m.reachCheat : (t >= 0 && t <= m.reachCheat));
					if (m.triggerBot > 0) { // only attack when the crosshair is on the target
						if (!(t >= 0 && t <= m.reachCheat)) { inReach = false; swing = false; attack = false; }
					}
					if (attack) {
						swing = true;
						lands = inReach && !(m.failSwing > 0 && r.nextDouble() < m.failSwing);
						if (m.triggerBot > 0) nextAttack = s + 12;
						else {
							int iv = m.hitMin + r.nextInt(Math.max(1, m.hitMax - m.hitMin + 1));
							if (m.hitJitter > 0) iv += (int) Math.round(r.nextGaussian() * m.hitJitter);
							nextAttack = s + Math.max(5, iv);
						}
					}
				}
				double dispYawS = shownYaw, dispPitchS = shownPitch;
				dispX[s] = ax; dispZ[s] = az; dispY[s] = ay; dispYaw[s] = dispYawS; dispPitch[s] = dispPitchS;
				if (swing) { final boolean L = lands; events.add(() -> { Engine.onSwing(2, 0); if (L) Engine.onDamage(1, 2, 2); }); }
				else {
					double ex2 = m.cps / 20.0; int nsw = (int) ex2 + (r.nextDouble() < ex2 - (int) ex2 ? 1 : 0);
					if (m.cps < 12) nsw = (r.nextDouble() < ex2 * (0.6 + 0.8 * r.nextDouble())) ? 1 : 0;
					for (int q = 0; q < nsw; q++) events.add(() -> Engine.onSwing(2, 0));
				}
			}
			int s = Math.max(0, sDone);
			a.setPos(dispX[s], dispY[s], dispZ[s]);
			a.headYaw = (float) dispYaw[s]; a.xRot = (float) dispPitch[s];
			a.onGround = dispY[s] <= 0.001;
			SimTest.me.setPos(mx[T], 0, mz[T]);
			SimTest.conn.infos.get(a.uuid).latency = Math.max(5, (int) (m.ping * (0.85 + 0.3 * r.nextDouble())));
			for (Runnable e : events) e.run();
			SimTest.tick();
			harvest(res, T, seen);
		}
		return res;
	}

	static boolean FORCE_CONFIRM;
	static Res melee2(M m, long seed) throws Exception { FORCE_CONFIRM = true; try { return melee(m, seed); } finally { FORCE_CONFIRM = false; } }

	// ------------------------------------------------------------------ mace / swap scenarios
	static final int LEGIT_DIVE = 0, SANDWICH = 1, ATTR_SWAP = 2, VELARIS = 3, MACEKILL = 4, STUN_CHEAT = 5, STUN_HUMAN = 6, LATE_SWAP_HUMAN = 7, WINDCHARGE_HUMAN = 8, LUNGE_SWAP = 9, LUNGE_HUMAN = 10;

	static Res mace(int kind, long seed) throws Exception {
		Random r = new Random(seed);
		SimTest.setup();
		AbstractClientPlayer a = SimTest.mk(2, "X");
		Res res = new Res(); int[] seen = {0};
		boolean cheat = kind == SANDWICH || kind == ATTR_SWAP || kind == VELARIS || kind == MACEKILL || kind == STUN_CHEAT || kind == LUNGE_SWAP;
		SimTest.conn.infos.get(a.uuid).latency = 40 + r.nextInt(100);
		SimTest.equip(2, kind == STUN_CHEAT || kind == STUN_HUMAN ? "netherite_axe" : kind == LUNGE_SWAP || kind == LUNGE_HUMAN ? "diamond_spear" : "diamond_sword");
		int T = 0;
		double noise = cheat ? 0.3 : 3.0;
		double frac = kind == VELARIS ? 0.65 : 0.55;
		SimTest.me.setPos(0, 0, 0);
		while (T < TICKS) {
			// ---- one cycle: approach on the ground, climb/launch, fall, smash, recover
			int stand = 30 + r.nextInt(50);
			double H = 4 + r.nextDouble() * 16;
			if (kind == MACEKILL || kind == STUN_CHEAT || kind == STUN_HUMAN || kind == LUNGE_SWAP || kind == LUNGE_HUMAN) H = 0;
			double dist = 2.0 + r.nextDouble() * 0.8;
			double ang = r.nextDouble() * 6.28;
			double yy = 0.0;
			int fallTicks = (int) Math.ceil(Math.sqrt(2 * H / 0.08 * 1.1));
			// schedule (ticks relative to cycle start)
			int tHit = stand + fallTicks;
			Map<Integer, List<Runnable>> ev = new TreeMap<>();
			final double[] st = {0};
			if (kind == LEGIT_DIVE) {
				int swapAt = Math.max(1, stand - 20 - r.nextInt(30));
				ev.computeIfAbsent(swapAt, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tHit + 25 + r.nextInt(30), k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_sword"));
			} else if (kind == LATE_SWAP_HUMAN || kind == WINDCHARGE_HUMAN) {
				int before = 4 + r.nextInt(12); // 200..800 ms before the smash, during the fall
				ev.computeIfAbsent(tHit - before, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tHit + 8 + r.nextInt(30), k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_sword"));
			} else if (kind == SANDWICH) {
				int pre = 1 + r.nextInt(2);
				int post = 1 + r.nextInt(3);
				ev.computeIfAbsent(tHit - pre, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tHit + post, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_sword"));
			} else if (kind == ATTR_SWAP) {
				int held = 1 + r.nextInt(2);
				ev.computeIfAbsent(tHit - 1 - held, k -> new ArrayList<>()).add(() -> SimTest.equip(2, r.nextBoolean() ? "netherite_axe" : "diamond_spear"));
				ev.computeIfAbsent(tHit - 1, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tHit + 2 + r.nextInt(3), k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_sword"));
			} else if (kind == VELARIS) {
				ev.computeIfAbsent(tHit - 2 - r.nextInt(3), k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tHit + 40 + r.nextInt(40), k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_sword"));
			} else if (kind == MACEKILL) {
				ev.computeIfAbsent(5, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tHit + 60, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_sword"));
			} else if (kind == STUN_CHEAT) {
				int tAxe = stand; int gap = 1 + r.nextInt(2);
				ev.computeIfAbsent(tAxe, k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tAxe + gap, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tAxe + gap + 1 + r.nextInt(2), k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tAxe + 30, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "netherite_axe"));
			} else if (kind == STUN_HUMAN) {
				int tAxe = stand; int gap = 6 + r.nextInt(14);
				ev.computeIfAbsent(tAxe, k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tAxe + gap, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "mace"));
				ev.computeIfAbsent(tAxe + gap + 3 + r.nextInt(5), k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tAxe + 40, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "netherite_axe"));
			} else if (kind == LUNGE_SWAP) {
				int tHit0 = stand;
				ev.computeIfAbsent(tHit0, k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tHit0 + 1, k -> new ArrayList<>()).add(() -> SimTest.equip(2, r.nextBoolean() ? "mace" : "netherite_axe"));
				ev.computeIfAbsent(tHit0 + 2 + r.nextInt(2), k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tHit0 + 30, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_spear"));
			} else if (kind == LUNGE_HUMAN) {
				int tHit0 = stand; int gap = 8 + r.nextInt(15);
				ev.computeIfAbsent(tHit0, k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tHit0 + gap, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "netherite_axe"));
				ev.computeIfAbsent(tHit0 + gap + 4 + r.nextInt(6), k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); });
				ev.computeIfAbsent(tHit0 + 50, k -> new ArrayList<>()).add(() -> SimTest.equip(2, "diamond_spear"));
			}
			boolean smash = H > 0;
			if (smash) {
				final int fk = kind;
				ev.computeIfAbsent(tHit, k -> new ArrayList<>()).add(() -> {
					Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2);
					double fall = st[0];
					SimTest.me.health = (float) Math.max(1.0, 20 - (6 + 2.2 * Math.max(0, fall - 1.5)));
				});
			}
			if (kind == MACEKILL) {
				ev.computeIfAbsent(tHit, k -> new ArrayList<>()).add(() -> { Engine.onSwing(2, 0); Engine.onDamage(1, 2, 2); SimTest.me.health = 3f; });
			}
			int cycleLen = tHit + 70 + r.nextInt(50);
			double vy = 0; double fallBase = H;
			for (int c = 0; c < cycleLen && T < TICKS; c++, T++) {
				// my position (slight strafing)
				double mx = 0.5 * Math.sin(T * 0.04), mz = 0.3 * Math.sin(T * 0.027);
				SimTest.me.setPos(mx, 0, mz);
				if (c == 0) SimTest.me.health = 20f;
				double y;
				if (smash) {
					if (c < stand) y = 0.0; else if (c <= tHit) { double tt = c - stand; y = Math.max(0, H - 0.5 * 0.08 * tt * tt * 1.0 * (H / (0.5 * 0.08 * fallTicks * fallTicks))); } else y = 0.0;
					st[0] = Math.max(st[0], H - y);
				} else y = 0.0;
				double rr = dist - (c > stand && c < tHit ? 0.0 : 0.0);
				double px = mx + rr * Math.sin(ang + c * 0.02), pz = mz + rr * Math.cos(ang + c * 0.02);
				a.setPos(px, y, pz);
				a.onGround = y <= 0.001;
				// aim at me (cheat precise, human noisy and lagging)
				double ey = y + 1.62;
				double wy = yawTo(mx - px, mz - pz), wp = pitchTo(mx - px, frac * 1.8 - ey, mz - pz);
				a.headYaw = (float) (wy + r.nextGaussian() * noise); a.xRot = (float) (wp + r.nextGaussian() * noise);
				if (kind == MACEKILL || kind == STUN_CHEAT || kind == LUNGE_SWAP) { a.headYaw = (float) (wy + r.nextGaussian() * 0.3); a.xRot = (float) wp; }
				List<Runnable> es = ev.get(c);
				if (es != null) for (Runnable e : es) e.run();
				SimTest.tick();
				harvest(res, T, seen);
			}
		}
		return res;
	}

	// ------------------------------------------------------------------ totem scenarios
	static Res totem(boolean bot, long seed) throws Exception {
		Random r = new Random(seed);
		SimTest.setup();
		AbstractClientPlayer a = SimTest.mk(2, "X");
		Res res = new Res(); int[] seen = {0};
		a.offHand = SimTest.item("totem_of_undying");
		int T = 0; int nextPop = 40 + r.nextInt(60);
		int pops = 0;
		double humanMed = 5 + r.nextInt(8), humanSd = 1.5 + r.nextDouble() * 3; // 250..650 ms median, human spread
		int botGap = 1 + r.nextInt(3); double botSd = r.nextDouble() < 0.5 ? 0 : 0.5;
		int state = 0; int wait = 0;
		for (; T < TICKS; T++) {
			a.setPos(0, 0, 3); a.headYaw = 180; a.xRot = 0;
			if (T == nextPop && state == 0) {
				Engine.onEntityEvent(a, (byte) 35);
				state = 1; wait = 1;
			} else if (state == 1 && --wait <= 0) {
				SimTest.offhand(2, ItemStack.EMPTY);
				state = 2;
				int gap = bot ? (int) Math.max(1, Math.round(botGap + r.nextGaussian() * botSd)) : (int) Math.max(2, Math.round(humanMed + r.nextGaussian() * humanSd));
				wait = gap;
			} else if (state == 2 && --wait <= 0) {
				SimTest.offhand(2, SimTest.item("totem_of_undying"));
				state = 0; pops++;
				nextPop = T + 60 + r.nextInt(300);
			}
			SimTest.tick();
			harvest(res, T, seen);
		}
		return res;
	}

	// ------------------------------------------------------------------ anti-knockback scenarios (I hit them)
	/** kind: 0 cheat full cancel, 1 cheat 80% chance cancel, 2 legit standing/retreating, 3 legit running at me, 4 legit cornered (wall), 5 legit fleeing */
	static Res knockback(int kind, long seed) throws Exception {
		Random r = new Random(seed);
		SimTest.setup();
		AbstractClientPlayer a = SimTest.mk(2, "X");
		Res res = new Res(); int[] seen = {0};
		SimTest.me.setPos(0, 0, 0);
		double z = 3.0, vr = 0; int nextHit = 20, lastHitT = -99;
		double vw = kind == 3 ? -0.22 : kind == 5 ? 0.22 : 0.0;       // what they are trying to do
		double wall = kind == 4 ? 3.6 : 999;
		for (int T = 0; T < TICKS; T++) {
			if (T % 90 == 0 && kind != 4) vw = (kind == 2 ? (r.nextDouble() < 0.5 ? 0.0 : 0.22 * (r.nextBoolean() ? 1 : -1)) : vw);
			if (T == nextHit) {
				Engine.onDamage(2, 1, 1); lastHitT = T;
				nextHit = T + 11 + r.nextInt(7);
				boolean cancel = kind == 0 || (kind == 1 && r.nextDouble() < 0.8);
				double K = r.nextDouble() < 0.4 ? 0.9 : 0.4;
				if (!cancel) vr = vr / 2 + K;
			}
			double vwNow = (vw < 0 && z < 2.0) || (vw > 0 && z > 40) || T - lastHitT < 5 ? 0 : vw; // humans need ~250 ms to react to a hit
			vr = 0.546 * vr + 0.454 * vwNow;
			z += vr;
			if (z > wall) { z = wall; vr = 0; }
			if (z < 1.3) { z = 1.3; vr = Math.max(0, vr); }
			SimTest.me.setPos(0, 0, Math.max(0, z - 3.4)); // I follow them, so the fight stays in range
			a.setPos(0.8 * Math.sin(T * 0.1) + r.nextGaussian() * 0.01, 0, z);
			a.headYaw = 180; a.xRot = 0;
			SimTest.tick();
			harvest(res, T, seen);
		}
		return res;
	}


	// ------------------------------------------------------------------ movement scenarios
	/** Generates a 60 s walk with the named behaviour. Positions are per-tick, vanilla-like physics, with network jitter. */
	static Res move(String kind, long seed) throws Exception {
		Random r = new Random(seed);
		SimTest.setup();
		AbstractClientPlayer a = SimTest.mk(2, "X");
		SimTest.me.setPos(30, 0, 30);
		Res res = new Res(); int[] seen = {0};
		SimTest.conn.infos.get(a.uuid).latency = 30 + r.nextInt(120);
		double x = 0, y = 0, z = 0, vy = 0, hx = 0, hz = 0; double yaw = r.nextDouble() * 360; boolean ground = true;
		double speedMul = 1.0; int use = 0; double pendX = 0, pendY = 0, pendZ = 0; boolean pend = false;
		int phase = 0; int phaseLeft = 0; double airT = 0;
		double jitterP = 0.03 + r.nextDouble() * 0.08;
		for (int T = 0; T < TICKS; T++) {
			if (phaseLeft-- <= 0) { phase = r.nextInt(6); phaseLeft = 20 + r.nextInt(60); yaw += r.nextGaussian() * 60; }
			double sin = Math.sin(Math.toRadians(yaw)), cos = Math.cos(Math.toRadians(yaw));
			double walk = 0.215, sprint = 0.28;
			double want = 0; boolean jumpNow = false;
			a.usingItem = false;
			// ---- legit behaviours
			switch (kind) {
				case "legit-run": want = (phase % 3 == 0) ? 0 : sprint; break;
				case "legit-sprintjump": want = sprint; jumpNow = ground && phase != 2; break;
				case "legit-speed2-bhop": want = sprint * 1.4; jumpNow = ground; break;
				case "legit-stairs": want = sprint; break;
				case "legit-eating": want = phase % 2 == 0 ? 0.065 : 0; a.usingItem = phase % 2 == 0; break;
				case "legit-windcharge": want = walk; if (ground && r.nextDouble() < 0.01) { vy = 1.4 + 0.5 * r.nextDouble(); ground = false; } break;
				case "legit-cobweb": want = 0.03; break;
				case "legit-falls": want = sprint; if (ground && r.nextDouble() < 0.01) { vy = 1.0 + 0.4 * r.nextDouble(); ground = false; } break;
				case "legit-pillar": want = 0; jumpNow = ground; break;
				// ---- cheats
				case "cheat-speed": want = sprint * 2.6; break;
				case "cheat-bhop-fast": want = 0.9; jumpNow = ground; break;
				case "cheat-fly-hover": want = 0.2; if (ground) { vy = 0.42; ground = false; } break;
				case "cheat-glide": want = 0.2; break;
				case "cheat-fly-up": want = 0.0; break;
				case "cheat-step": want = sprint; break;
				case "cheat-noslow": want = sprint; a.usingItem = true; break;
				case "cheat-strafe": want = sprint * 1.3; jumpNow = ground; break;
				default: break;
			}
			double dx = want * -sin, dz = want * cos;
			if (kind.equals("cheat-strafe") && !ground && T % 3 == 0) { yaw += 40 * (r.nextBoolean() ? 1 : -1); }
			if (kind.equals("legit-sprintjump") || kind.equals("legit-speed2-bhop")) { if (!ground && T % 15 == 0) yaw += 8; }
			if (ground || kind.equals("legit-cobweb") || kind.equals("cheat-bhop-fast")) { hx = dx; hz = dz; }
			else { hx = 0.91 * hx + 0.02 * (dx / Math.max(0.01, want) * 1.0) * (want > 0 ? 1 : 0); hz = 0.91 * hz + 0.02 * (dz / Math.max(0.01, want)) * (want > 0 ? 1 : 0); }
			if (kind.equals("cheat-strafe") && !ground) { double sp = Math.hypot(hx, hz); sp = Math.max(sp, 0.3); hx = sp * -Math.sin(Math.toRadians(yaw)); hz = sp * Math.cos(Math.toRadians(yaw)); }
			if (jumpNow) { vy = 0.42; ground = false; }
			// vertical
			boolean flying = false;
			if (kind.equals("cheat-fly-hover")) { vy = 0; flying = true; ground = false; y = Math.max(y, 3); }
			else if (kind.equals("cheat-glide")) { if (T > 20) { vy = -0.05; flying = true; ground = false; y = Math.max(y, 8); } }
			else if (kind.equals("cheat-fly-up")) { vy = 0.2; flying = true; ground = false; }
			else if (kind.equals("legit-cobweb")) { vy = -0.05; ground = false; if (T == 0) y = 80; }
			if (!ground && !flying && !kind.equals("legit-cobweb")) { vy = (vy - 0.08) * 0.98; }
			x += hx; z += hz; y += vy;
			if (!ground && !flying && y <= 0 && vy < 0) { y = 0; vy = 0; ground = true; }
			
			if (kind.equals("legit-stairs")) { y = Math.floor((x * -sin + z * cos) * 0.5); y = Math.max(0, Math.round(Math.abs(x) + Math.abs(z)) * 0.5); ground = true; vy = 0; if (T % 5 != 0) y = Math.floor(y * 2) / 2; }
			if (kind.equals("cheat-step") && T % 25 == 0) { y += 1.0; ground = true; vy = 0; }
			if (kind.equals("cheat-step") && ground && y > 0 && T % 25 == 5) { y -= 1.0; }
			if (kind.equals("legit-pillar")) { /* jumps in place and places a block each jump: y rises 1 per jump, one jump per ~12 ticks */ if (ground && T % 12 == 0) { y += 0; } }
			// network jitter: sometimes the update arrives a tick late and merged with the next
			if (r.nextDouble() < jitterP) { pend = true; pendX = x; pendY = y; pendZ = z; }
			else { a.setPos(pend ? pendX : x, pend ? pendY : y, pend ? pendZ : z); pend = false; }
			SimTest.me.setPos(x + 3, y, z + 3);
			a.onGround = ground;
			a.headYaw = (float) yaw; a.xRot = 0;
			a.sprinting = want > 0.25;
			SimTest.tick();
			harvest(res, T, seen);
		}
		return res;
	}

	// ------------------------------------------------------------------ reporting
	interface Gen { Res run(long seed) throws Exception; }

	static class Row { String name; int n, clips; List<Integer> ticks = new ArrayList<>(); Map<String, Integer> fired = new TreeMap<>(); int raw; String sample; }

	static Row batch(String name, int n, long seed0, Gen g) throws Exception {
		Row row = new Row(); row.name = name; row.n = n;
		for (int i = 0; i < n; i++) {
			Res res = g.run(seed0 + i * 7919L);
			row.raw += res.raw;
			if (res.clipTick >= 0) { row.clips++; row.ticks.add(res.clipTick); }
			for (String k : res.checks.keySet()) row.fired.merge(k, 1, Integer::sum);
			if (row.sample == null && res.clipTick < 0 && res.raw > 0) row.sample = res.lines.isEmpty() ? null : res.lines.get(0);
		}
		return row;
	}

	static String med(List<Integer> t) {
		if (t.isEmpty()) return "-";
		Collections.sort(t);
		return String.format("%.1fs", t.get(t.size() / 2) / 20.0);
	}

	static String top(Row r) {
		StringBuilder sb = new StringBuilder();
		r.fired.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(4)
			.forEach(e -> sb.append(e.getKey()).append(" ").append(e.getValue() * 100 / r.n).append("%, "));
		return sb.length() > 2 ? sb.substring(0, sb.length() - 2) : "-";
	}

	static void print(String title, boolean cheat, List<Row> rows) {
		System.out.println("\n### " + title);
		System.out.println("| Model | runs | " + (cheat ? "clipped | median time to clip" : "false clips | raw flags/run") + " | checks that fired (share of runs) |");
		System.out.println("|---|---|---|---|---|");
		for (Row r : rows) {
			String a = cheat ? (r.clips * 100 / r.n) + "% | " + med(r.ticks) : (r.clips + " (" + String.format("%.1f%%", r.clips * 100.0 / r.n) + ") | " + String.format("%.2f", r.raw / (double) r.n));
			System.out.println("| " + r.name + " | " + r.n + " | " + a + " | " + top(r) + " |");
		}
	}

	// ------------------------------------------------------------------ populations
	static M human(String name, double noise, double kb, int lag, int hitMin, int hitMax, int ping, double sloppy) {
		M m = new M(); m.name = name; m.noise = noise; m.kb = kb; m.lag = lag; m.hitMin = hitMin; m.hitMax = hitMax; m.ping = ping; m.sloppy = sloppy;
		m.reachCheat = 3.0; m.netJitter = ping > 120 ? 0.12 : 0.04; m.cps = 6 + ping % 5;
		return m;
	}

	static M cheatAura(String name, double frac, double noise, double kSmooth, int silent, double reach, int hmin, int hmax, double jit) {
		M m = new M(); m.name = name; m.aimFrac = frac; m.noise = noise; m.kSmooth = kSmooth; m.silent = silent;
		m.reachCheat = reach; m.ignoreRay = true; m.hitMin = hmin; m.hitMax = hmax; m.hitJitter = jit; m.ping = 50;
		m.radMean = Math.min(reach, 3.0) - 0.1; m.radAmp = Math.max(0.5, reach * 0.35); m.cps = 8;
		return m;
	}

	public static void main(String[] args) throws Exception {
		com.cheatclip.detect.Clock.use(() -> SimTest.fakeNs);
		int NH = args.length > 0 ? Integer.parseInt(args[0]) : 60;
		int NC = args.length > 1 ? Integer.parseInt(args[1]) : 30;
		boolean verbose = System.getenv("VERBOSE") != null;
		long t0 = System.currentTimeMillis();

		List<Row> hum = new ArrayList<>();
		hum.add(batch("pro, low ping", NH, 100, s -> melee(human("pro", 1.0, 0.6, 1, 11, 13, 30, 0), s)));
		hum.add(batch("good, 80 ms", NH, 200, s -> melee(human("good", 2.0, 0.5, 2, 11, 15, 80, 0.02), s)));
		hum.add(batch("average, 120 ms", NH, 300, s -> melee(human("avg", 3.5, 0.4, 3, 10, 16, 120, 0.04), s)));
		hum.add(batch("novice, 180 ms (laggy)", NH, 400, s -> melee(human("novice", 5.0, 0.3, 4, 12, 22, 180, 0.08), s)));
		hum.add(batch("sprint-chaser (hits at max reach)", NH, 500, s -> { M m = human("chase", 2.5, 0.5, 2, 11, 15, 100, 0.03); m.sprintTapChase = true; m.radMean = 3.1; m.radAmp = 0.7; return melee(m, s); }));
		hum.add(batch("jump-crit player", NH, 600, s -> { M m = human("crit", 2.5, 0.5, 2, 11, 15, 70, 0.03); m.jumpCrit = 0.8; return melee(m, s); }));
		hum.add(batch("fast jitter clicker (14 cps)", NH, 700, s -> { M m = human("jit", 2.5, 0.5, 2, 9, 13, 70, 0.03); m.cps = 14; return melee(m, s); }));
		hum.add(batch("legit mace dive (swap early)", NH, 800, s -> mace(LEGIT_DIVE, s)));
		hum.add(batch("legit mace, swap during fall", NH, 900, s -> mace(LATE_SWAP_HUMAN, s)));
		hum.add(batch("human stun slam (250-700 ms)", NH, 1000, s -> mace(STUN_HUMAN, s)));
		hum.add(batch("human spear then axe", NH, 1100, s -> mace(LUNGE_HUMAN, s)));
		hum.add(batch("human totem re-equip (250-650 ms)", NH, 1200, s -> totem(false, s)));
		hum.add(batch("legit knockback: standing / wandering", NH, 1300, s -> knockback(2, s)));
		hum.add(batch("legit knockback: running at me", NH, 1400, s -> knockback(3, s)));
		hum.add(batch("legit knockback: fleeing", NH, 1450, s -> knockback(5, s)));
		hum.add(batch("legit knockback: cornered against a wall", NH, 1500, s -> knockback(4, s)));
		print("Legit players (false flags: lower is better)", false, hum);

		List<Row> ch = new ArrayList<>();
		ch.add(batch("Wurst Killaura (silent flick, centre 50%, range 5)", NC, 2000, s -> melee(cheatAura("wurst", 0.5, 0.2, 1, 2, 5.0, 10, 14, 2), s)));
		ch.add(batch("Wurst Killaura, look-at-target variant", NC, 2100, s -> melee(cheatAura("wurst2", 0.5, 0.2, 1, 0, 5.0, 10, 14, 2), s)));
		ch.add(batch("Wurst KillauraLegit (smooth, 3.0)", NC, 2200, s -> melee(cheatAura("wl", 0.5, 0.5, 0.45, 0, 3.0, 11, 15, 2), s)));
		ch.add(batch("Meteor KillAura (head 90%, range 4.5)", NC, 2300, s -> melee(cheatAura("meteor", 0.9, 0.2, 1, 0, 4.5, 10, 14, 2), s)));
		ch.add(batch("Meteor KillAura (feet, range 4.5)", NC, 2400, s -> melee(cheatAura("meteorf", 0.1, 0.2, 1, 0, 4.5, 10, 14, 2), s)));
		ch.add(batch("Velaris-style aura (65%, smooth 0.5, range 3.0)", NC, 2500, s -> melee(cheatAura("vel", 0.65, 0.4, 0.5, 0, 3.0, 10, 15, 2), s)));
		ch.add(batch("LiquidBounce-style (random centre 30-90%, smooth, 3.0)", NC, 2600, s -> { M m = cheatAura("lb", -1, 0.8, 0.5, 0, 3.0, 10, 15, 2); m.aimLo = 0.3; m.aimHi = 0.9; return melee(m, s); }));
		ch.add(batch("FDP/LB aura range 3.7, random centre", NC, 2700, s -> { M m = cheatAura("fdp", -1, 0.8, 0.5, 0, 3.7, 10, 15, 2); m.aimLo = 0.3; m.aimHi = 0.9; return melee(m, s); }));
		ch.add(batch("Closest-point aura, snap (1.8-era clients, range 4.2)", NC, 2650, s -> { M m = cheatAura("cp", 0.5, 0.3, 1, 0, 4.2, 10, 15, 2); m.aimFrac = 0.5; m.closest = true; return melee(m, s); }));
		ch.add(batch("Closest-point aura, silent flick (range 3.0)", NC, 2660, s -> { M m = cheatAura("cp2", 0.5, 0.3, 1, 2, 3.0, 10, 15, 2); m.closest = true; return melee(m, s); }));
		ch.add(batch("Closest-point aura, smooth 0.5, random jitter (range 3.0)", NC, 2670, s -> { M m = cheatAura("cp3", 0.5, 0.9, 0.5, 0, 3.0, 10, 15, 2); m.closest = true; return melee(m, s); }));
		ch.add(batch("Aura with hit-chance / fail swings (30% deliberate misses)", NC, 2680, s -> { M m = cheatAura("hc", 0.5, 0.5, 0.6, 0, 3.0, 10, 15, 2); m.failSwing = 0.3; return melee(m, s); }));
		ch.add(batch("Reach hack 3.5 (human aim)", NC, 2800, s -> { M m = human("r35", 2.0, 0.5, 2, 11, 15, 60, 0.02); m.reachCheat = 3.5; m.radMean = 3.3; m.radAmp = 0.7; return melee(m, s); }));
		ch.add(batch("Reach hack 4.5 (human aim)", NC, 2900, s -> { M m = human("r45", 2.0, 0.5, 2, 11, 15, 60, 0.02); m.reachCheat = 4.5; m.radMean = 3.8; m.radAmp = 1.0; return melee(m, s); }));
		ch.add(batch("Hitbox expand 0.5 (human aim)", NC, 3000, s -> { M m = human("hb", 4.0, 0.4, 2, 11, 15, 60, 0.0); m.expand = 0.5; return melee(m, s); }));
		ch.add(batch("TriggerBot 3.0 (human aim, exact cooldown)", NC, 3100, s -> { M m = human("tb", 2.5, 0.5, 2, 12, 12, 60, 0.0); m.triggerBot = 1; return melee(m, s); }));
		ch.add(batch("AimAssist (human + pull)", NC, 3200, s -> { M m = human("aa", 2.0, 0.5, 2, 11, 15, 60, 0.0); m.aimAssist = 0.3; return melee(m, s); }));
		ch.add(batch("MiniJump / hop criticals (0.25 hop before each hit)", NC, 3400, s -> { M m = human("mh", 2.0, 0.5, 2, 11, 15, 60, 0.0); m.miniHop = 1.0; return melee(m, s); }));
		ch.add(batch("AutoClicker 28 cps", NC, 3300, s -> { M m = human("ac", 2.5, 0.5, 2, 11, 15, 60, 0.03); m.cps = 28; return melee(m, s); }));
		ch.add(batch("Mace silent sandwich (Aegis / Meteor)", NC, 4000, s -> mace(SANDWICH, s)));
		ch.add(batch("Mace attribute swap (axe/spear -> mace -> back)", NC, 4100, s -> mace(ATTR_SWAP, s)));
		ch.add(batch("Velaris AutoMace (aim 65%, swap just before)", NC, 4200, s -> mace(VELARIS, s)));
		ch.add(batch("MaceKill fake fall (Trouser-Streak)", NC, 4300, s -> mace(MACEKILL, s)));
		ch.add(batch("1-tick stun slam (axe -> mace in 1-2 ticks)", NC, 4400, s -> mace(STUN_CHEAT, s)));
		ch.add(batch("AutoLungeSwap (spear hit -> instant swap hit)", NC, 4500, s -> mace(LUNGE_SWAP, s)));
		ch.add(batch("AutoTotem bot (1-3 ticks)", NC, 5000, s -> totem(true, s)));
		ch.add(batch("Velocity: full cancel", NC, 5100, s -> knockback(0, s)));
		ch.add(batch("Velocity: 80% chance cancel", NC, 5200, s -> knockback(1, s)));
		print("Modelled cheat clients (catch rate: higher is better)", true, ch);
		List<Row> mvLegit = new ArrayList<>(), mvCheat = new ArrayList<>();
		for (String k : new String[]{"legit-run", "legit-sprintjump", "legit-speed2-bhop", "legit-stairs", "legit-eating", "legit-windcharge", "legit-cobweb", "legit-falls"})
			mvLegit.add(batch(k.substring(6), NH, 7000 + k.length() * 13, s -> move(k, s)));
		for (String k : new String[]{"cheat-speed", "cheat-bhop-fast", "cheat-fly-hover", "cheat-glide", "cheat-fly-up", "cheat-step", "cheat-noslow", "cheat-strafe"})
			mvCheat.add(batch(k.substring(6), NC, 8000 + k.length() * 13, s -> move(k, s)));
		print("Legit movement (false flags)", false, mvLegit);
		print("Modelled movement cheats", true, mvCheat);
		System.out.println("\n(done in " + (System.currentTimeMillis() - t0) / 1000.0 + " s; " + NH + " legit runs and " + NC + " cheat runs per row, 60 s each)");
	}
}
