package com.cheatclip.detect;

import com.cheatclip.clip.ClipManager;
import com.cheatclip.config.CheatConfig;
import com.cheatclip.replay.ReplayData;
import com.cheatclip.replay.ReplayRecorder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Client-side suspicion engine. Everything runs on the main thread: the mixin forwards packet
 * events, the client tick drives movement checks and processes hits.
 * <p>
 * Design rules that keep false flags low:
 * <ul>
 * <li>Hits are analysed one tick late. A same-tick weapon swap arrives right AFTER the damage packet,
 * so analysing instantly would see the old weapon.</li>
 * <li>Geometry (reach, aim) is judged with the most generous lag estimate: the attacker is given the
 * benefit of the doubt over a window of nearby positions and rotations. Only hits that are impossible
 * even then count.</li>
 * <li>Nothing is flagged while the connection or server looks laggy (client stall, TPS dip, ping spike),
 * because bunched packets fake "same tick" timing.</li>
 * <li>Weak signals have to repeat; only physically impossible ones can trigger alone.</li>
 * </ul>
 * The client can still only say "suspicious", never "proven".
 */
public final class Engine {
	private static final long MS = 1_000_000L;
	private static final long SEC = 1_000_000_000L;

	private record Hit(long ns, int attackerId, int victimId, boolean inferred) {}

	/** Last time a hook-delivered damage event arrived for a victim (suppresses the polling fallback). */
	private static final Map<Integer, Long> HOOK_HIT = new HashMap<>();
	private static int inferredCount;

	private record Eval(double bestDist, boolean plausible, boolean lenient, boolean fresh, boolean edge) {}

	private static final Map<Integer, PlayerTrack> TRACKS = new HashMap<>();
	private static final Map<Integer, Long> MY_TARGETS = new HashMap<>();
	private static final List<Hit> PENDING = new ArrayList<>();
	private static final PlayerTrack ME = new PlayerTrack(-1);
	/** My health + absorption for the last 16 ticks (index 0 = newest). Used to measure how hard a hit really was. */
	private static final float[] HP = new float[16];

	// server TPS estimate from world-time packets
	private static double tps = 20.0;
	private static long lastTimeNs;
	private static long lastGameTime = -1;

	// lag guard
	private static long lastTickNs;
	private static long lagUntil;
	private static int lastMyPing = -1;
	private static int tickCounter;

	private Engine() {}

	/** Counts how many times each observer hook fired (0 time, 1 swing, 2 equip, 3 event, 4 damage). */
	public static final int[] HOOKS = new int[5];

	public static void hook(int i) {
		HOOKS[i]++;
	}

	public static double tps() {
		return tps;
	}

	/** How many clips the engine has asked for (read by tests; the player only ever sees the "Clip saved" pop-up). */
	public static int CLIPS;

	public static void reset() {
		CLIPS = 0;
		Autoclip.reset();
		TRACKS.clear();
		MY_TARGETS.clear();
		PENDING.clear();
		CONFIRMS.clear();
		HOOK_HIT.clear();
		inferredCount = 0;
		java.util.Arrays.fill(HOOKS, 0);
		ME.clearHistory();
		tps = 20.0;
		lastGameTime = -1;
		lastTimeNs = 0;
		lastTickNs = 0;
		lagUntil = 0;
		lastMyPing = -1;
	}

	/** Something (detector or Autoclip) wants the game events. */
	private static boolean active() {
		Minecraft mc = Minecraft.getInstance();
		CheatConfig c = CheatConfig.get();
		return (c.cheatclipEnabled || c.autoclipEnabled) && mc.level != null && mc.player != null;
	}

	/** The cheat detector specifically is on. */
	private static boolean detecting() {
		return CheatConfig.get().cheatclipEnabled && active();
	}

	/** True while timing evidence is unreliable (client stalled, server lagging, ping spike). */
	private static boolean lagSuspect(long now) {
		return now < lagUntil || (lastTickNs != 0 && now - lastTickNs > 120 * MS);
	}

	// ------------------------------------------------------------------ helpers

	static int ping(UUID id) {
		var conn = Minecraft.getInstance().getConnection();
		if (conn == null) {
			return 0;
		}
		PlayerInfo info = conn.getPlayerInfo(id);
		return info == null ? 0 : info.getLatency();
	}

	/** Track for a real player (tab-list entry). Returns null for NPCs and fake players. */
	private static PlayerTrack track(AbstractClientPlayer p) {
		PlayerTrack t = TRACKS.get(p.getId());
		if (t != null) {
			return t;
		}
		var conn = Minecraft.getInstance().getConnection();
		if (conn == null || conn.getPlayerInfo(p.getUUID()) == null) {
			return null;
		}
		t = new PlayerTrack(p.getId());
		t.name = p.getName().getString();
		t.main = Weapon.of(p.getMainHandItem());
		t.baseWeapon = t.main;
		t.offhandTotem = Weapon.isTotem(p.getOffhandItem());
		t.eyeH = p.getEyeHeight();
		TRACKS.put(p.getId(), t);
		return t;
	}

	private static boolean within(Minecraft mc, Entity e) {
		double r = CheatConfig.get().watchRadius;
		return mc.player != null && mc.player.distanceToSqr(e) <= r * r;
	}

	// ------------------------------------------------------------------ packet events

	/** World-time packet: gives us the server's real tick rate. */
	public static void onTime(long gameTime) {
		long now = Clock.now();
		if (lastGameTime >= 0 && lastTimeNs != 0) {
			double dt = (now - lastTimeNs) / 1e9;
			double dTicks = gameTime - lastGameTime;
			if (dt > 0.5 && dTicks >= 0) {
				double sample = Math.min(20.0, dTicks / dt);
				tps = tps * 0.6 + sample * 0.4;
				if (sample < 18.8) {
					lagUntil = Math.max(lagUntil, now + 8 * SEC);
				}
			}
		}
		lastGameTime = gameTime;
		lastTimeNs = now;
	}

	public static void onSwing(int entityId, int action) {
		if (!detecting() || (action != 0 && action != 3)) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Entity e = mc.level.getEntity(entityId);
		if (!(e instanceof AbstractClientPlayer ap) || ap == mc.player || !within(mc, ap)) {
			return;
		}
		PlayerTrack t = track(ap);
		if (t == null) {
			return;
		}
		long now = Clock.now();
		t.addSwing(now);
		int n = t.swingsWithin(now, SEC);
		if (n >= 24 && now - t.cooldownClickNs > 3 * SEC) {
			t.cooldownClickNs = now;
			flag(ap, t, Check.AUTOCLICK, 2.0, n + " swings in 1s", now);
		}
	}

	public static void onEntityEvent(Entity entity, byte event) {
		if (!active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Autoclip.onEvent(entity, event, Clock.now()); // 35 = totem popped, 3 = died
		if (event == 35 || event == 3) {
			ReplayRecorder.event(event == 35 ? ReplayData.POP : ReplayData.DEATH, entity.getId(), -1, 0, "");
		}
		if (event != 35 || !CheatConfig.get().cheatclipEnabled) {
			return;
		}
		if (entity == mc.player) {
			ME.popNs = Clock.now();
		}
		if (entity instanceof AbstractClientPlayer ap && ap != mc.player && within(mc, ap)) {
			PlayerTrack t = track(ap);
			if (t != null) {
				t.popNs = Clock.now();
			}
		}
	}

	public static void onEquipment(int entityId, ItemStack main, ItemStack off) {
		if (!detecting()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Entity e = mc.level.getEntity(entityId);
		if (!(e instanceof AbstractClientPlayer ap) || ap == mc.player || !within(mc, ap)) {
			return;
		}
		PlayerTrack t = track(ap);
		if (t == null) {
			return;
		}
		long now = Clock.now();

		if (main != null) {
			Weapon w = Weapon.of(main);
			if (w != t.main) {
				t.main = w;
				t.equip.add(new PlayerTrack.EquipChange(now, w));
				while (t.equip.size() > 8) {
					t.equip.remove(0);
				}
			}
		}
		if (off != null) {
			boolean totem = Weapon.isTotem(off);
			if (totem && !t.offhandTotem && t.popNs > 0) {
				long gap = now - t.popNs;
				t.popNs = 0;
				if (gap <= 3 * SEC) {
					int pg = ping(ap.getUUID());
					// time left after the network round trip. Tab-list ping is coarse, so allow slack
					// on both sides and ignore results that are clearly nonsense.
					double reaction = gap / (double) MS - pg;
					// TotemGuard idea: a bot re-equips with the same delay every time (std-dev < 15 ms over 5 pops)
					t.addTotemGap(gap / MS);
					if (t.totemGapN >= 4) {
						int n = Math.min(t.totemGapN, t.totemGaps.length);
						double mean = 0;
						long mx = Long.MIN_VALUE, mn = Long.MAX_VALUE;
						for (int i = t.totemGaps.length - n; i < t.totemGaps.length; i++) {
							mean += t.totemGaps[i];
							mx = Math.max(mx, t.totemGaps[i]);
							mn = Math.min(mn, t.totemGaps[i]);
						}
						mean /= n;
						// client timing is tick-quantised (50 ms), so "identical" means within one tick
						if (mx - mn <= 55 && mean < 400) {
							flag(ap, t, Check.AUTOTOTEM, 3.0,
								String.format("%d totem re-equips all %d-%dms apart (robotic timing)", n, mn, mx), now);
						}
					}
					if (reaction >= -40 && reaction < 60) {
						double w = reaction < 20 ? 4.5 : 3.0;
						flag(ap, t, Check.AUTOTOTEM, w,
							String.format("totem back %.0fms after pop (ping %d, reaction ~%.0fms)",
								gap / (double) MS, pg, Math.max(0, reaction)), now);
					}
				}
			}
			t.offhandTotem = totem;
		}
	}

	/** Any damage event. causeId/directId are entity ids, -1 if none. Only melee is kept. */
	public static void onDamage(int victimId, int causeId, int directId) {
		if (!active()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		ClientLevel lv = mc.level;
		LocalPlayer me = mc.player;
		long now = Clock.now();

		PlayerTrack vt = TRACKS.get(victimId);
		if (vt != null) {
			vt.lastHurtNs = now; // knockback exemption for movement checks
		}
		if (causeId < 0 || causeId != directId) {
			return; // not melee
		}
		Entity victim = lv.getEntity(victimId);
		Entity attacker = lv.getEntity(causeId);
		if (victim == null || attacker == null) {
			return;
		}
		HOOK_HIT.put(victimId, now);
		registerHit(mc, me, attacker, victim, now, false);
	}

	/** Shared by the damage hook and the hurt-time polling fallback. */
	private static void registerHit(Minecraft mc, LocalPlayer me, Entity attacker, Entity victim, long now, boolean inferred) {
		int causeId = attacker.getId();
		int victimId = victim.getId();
		if (attacker instanceof LivingEntity && victim instanceof LivingEntity) { // for replay clips: who hit whom, from how far
			ReplayRecorder.hit(causeId, victimId, ReplayData.reach(attacker.getX(), attacker.getY() + attacker.getEyeHeight(),
				attacker.getZ(), victim.getX(), victim.getY(), victim.getZ(), victim.getBbWidth(), victim.getBbHeight()));
		}
		if (attacker == me) {
			MY_TARGETS.put(victimId, now);
			Autoclip.onMyHit(mc, me, victim, now);
			if (CheatConfig.get().cheatclipEnabled && victim instanceof AbstractClientPlayer vp && vp != me) {
				PlayerTrack t = track(vp);
				if (t != null) { // restart the anti-knockback measurement from this hit
					double ux = vp.getX() - me.getX();
					double uz = vp.getZ() - me.getZ();
					double ul = Math.hypot(ux, uz);
					t.kbPending = ul >= 0.3 && t.samples >= 6;
					if (t.kbPending) {
						t.kbNs = now;
						t.kbX = vp.getX();
						t.kbZ = vp.getZ();
						t.kbUx = ux / ul;
						t.kbUz = uz / ul;
						// their own speed away from me just before the hit: knockback must show up on top of it
						double pre = ((t.x(0) - t.x(4)) * t.kbUx + (t.z(0) - t.z(4)) * t.kbUz) / 4.0;
						t.kbV0 = Math.max(-0.35, Math.min(0.35, pre));
					}
				}
			}
			return;
		}
		if (!CheatConfig.get().cheatclipEnabled
			|| !(attacker instanceof AbstractClientPlayer ap) || !(victim instanceof LivingEntity) || !within(mc, ap)) {
			return;
		}

		CheatConfig cfg = CheatConfig.get();
		if (cfg.involvedOnly) {
			Long mine = MY_TARGETS.get(causeId);
			double r = cfg.involvedRadius;
			boolean involved = victim == me
				|| (mine != null && now - mine < 15 * SEC)
				|| me.distanceToSqr(ap) <= r * r;
			if (!involved) {
				return;
			}
		}
		PENDING.add(new Hit(now, causeId, victimId, inferred));
	}

	// ------------------------------------------------------------------ geometry

	private static Vec3 look(float yawDeg, float pitchDeg) {
		float f = pitchDeg * 0.017453292F;
		float g = -yawDeg * 0.017453292F;
		float h = Mth.cos(g);
		float i = Mth.sin(g);
		float j = Mth.cos(f);
		float k = Mth.sin(f);
		return new Vec3(i * j, -k, h * j);
	}

	private static boolean ray(Vec3 eye, Vec3 dir, AABB box) {
		return box.contains(eye) || box.clip(eye, eye.add(dir.scale(8.0))).isPresent();
	}

	/**
	 * Feet position `k` ticks after the hit. `base` is how many ticks ago the hit happened, so history index
	 * base-k. Samples newer than the hit are real data (the displayed position catching up with the true one);
	 * beyond the newest sample the last velocity is extrapolated.
	 */
	private static Vec3 posAt(PlayerTrack tr, Entity e, int k, int base) {
		int back = base - k;
		if (tr != null && tr.samples >= 2) {
			if (back >= 0) {
				return new Vec3(tr.x(back), tr.y(back), tr.z(back));
			}
			int extra = -back;
			return new Vec3(
				tr.x(0) + (tr.x(0) - tr.x(1)) * extra,
				tr.y(0) + (tr.y(0) - tr.y(1)) * extra,
				tr.z(0) + (tr.z(0) - tr.z(1)) * extra);
		}
		double vx = e.getX() - e.xo;
		double vy = e.getY() - e.yo;
		double vz = e.getZ() - e.zo;
		return new Vec3(e.getX() - vx * back, e.getY() - vy * back, e.getZ() - vz * back);
	}

	private static AABB boxAt(Vec3 feet, float halfW, float height) {
		return new AABB(feet.x - halfW, feet.y, feet.z - halfW, feet.x + halfW, feet.y + height, feet.z + halfW);
	}

	private static float yawAt(PlayerTrack a, int j, int base) {
		int back = base - j;
		if (back >= 0) {
			return a.yaw(back);
		}
		float v = Math.max(-45f, Math.min(45f, a.yawVel()));
		return a.yaw(0) + v * -back;
	}

	private static float pitchAt(PlayerTrack a, int j, int base) {
		int back = base - j;
		if (back >= 0) {
			return a.pitch(back);
		}
		float v = Math.max(-30f, Math.min(30f, a.pitchVel()));
		return Math.max(-90f, Math.min(90f, a.pitch(0) + v * -back));
	}

	/**
	 * Judge a hit with the most generous lag estimate.
	 * Attacker: positions and rotations from 3 ticks back to 3 ticks extrapolated forward.
	 * Victim: positions across a similar window (shifted for yourself, since your own position is exact
	 * but the server saw you ~ping/2 earlier).
	 */
	private static Eval evaluate(PlayerTrack a, AbstractClientPlayer ap, Entity vic, PlayerTrack vt,
								 boolean vicIsMe, double lenientInflate, int base) {
		float hw = vic.getBbWidth() / 2f;
		float vh = vic.getBbHeight();

		int kvFrom = vicIsMe ? -3 : -1;
		int kvTo = vicIsMe ? 1 : 3;
		int nv = kvTo - kvFrom + 1;
		AABB[] vBoxes = new AABB[nv];
		for (int i = 0; i < nv; i++) {
			vBoxes[i] = boxAt(posAt(vt, vic, kvFrom + i, base), hw, vh);
		}

		double best = Double.MAX_VALUE;
		boolean plausible = false;
		boolean lenient = false;

		for (int ka = -3; ka <= 3; ka++) {
			Vec3 eye = posAt(a, ap, ka, base).add(0, a.eyeH, 0);
			for (AABB vb : vBoxes) {
				best = Math.min(best, Math.sqrt(vb.distanceToSqr(eye)));
			}
			if (lenient && plausible) {
				continue;
			}
			for (int j = -3; j <= 3; j++) {
				Vec3 dir = look(yawAt(a, j, base), pitchAt(a, j, base));
				for (AABB vb : vBoxes) {
					if (!lenient && ray(eye, dir, vb.inflate(lenientInflate))) {
						lenient = true;
					}
					if (!plausible && ray(eye, dir, vb.inflate(0.15))) {
						plausible = true;
					}
				}
			}
		}

		// Fresh entry / edge contact, judged against the current victim box with forward extrapolation
		// of the (interpolation-lagged) attacker rotation.
		AABB vNow = boxAt(posAt(vt, vic, 0, base), hw, vh);
		Vec3 eyeNow = posAt(a, ap, 0, base).add(0, a.eyeH, 0);
		boolean onNow = false;
		boolean core = false;
		AABB vCore = vNow.deflate(0.10);
		for (int j = 0; j <= 2; j++) {
			Vec3 dir = look(yawAt(a, j, base), pitchAt(a, j, base));
			if (ray(eyeNow, dir, vNow)) {
				onNow = true;
				if (ray(eyeNow, dir, vCore)) {
					core = true;
				}
			}
		}
		boolean fresh = false;
		if (onNow && a.samples >= base + 6) {
			Vec3 eyeB = posAt(a, ap, -4, base).add(0, a.eyeH, 0);
			AABB vBefore = boxAt(posAt(vt, vic, -4, base), hw, vh).inflate(0.1);
			boolean onBefore = ray(eyeB, look(yawAt(a, -4, base), pitchAt(a, -4, base)), vBefore);
			fresh = !onBefore;
		}
		boolean edge = onNow && !core;

		return new Eval(best, plausible, lenient, fresh, edge);
	}

	// ------------------------------------------------------------------ hit analysis

	private static void processHit(Hit h, long now) {
		Minecraft mc = Minecraft.getInstance();
		ClientLevel lv = mc.level;
		LocalPlayer me = mc.player;
		if (lv == null || me == null) {
			return;
		}
		Entity atk = lv.getEntity(h.attackerId());
		Entity vic = lv.getEntity(h.victimId());
		if (!(atk instanceof AbstractClientPlayer ap) || vic == null || ap == me || ap.isSpectator()) {
			return;
		}
		PlayerTrack t = TRACKS.get(ap.getId());
		if (t == null || t.samples < 4) {
			return;
		}
		CheatConfig cfg = CheatConfig.get();
		boolean vicIsMe = vic == me;
		PlayerTrack vt = vicIsMe ? ME : TRACKS.get(vic.getId());

		int pa = ping(ap.getUUID());
		int pv = vic instanceof AbstractClientPlayer vp ? ping(vp.getUUID()) : pa;
		int worstPing = Math.max(pa, Math.max(pv, ping(me.getUUID())));
		double inflate = worstPing > 150 ? 0.8 : worstPing > 100 ? 0.5 : 0.4;
		// hits guessed from hurt-time are only trusted for aim/reach once the damage hook is known to be dead
		boolean trusted = !h.inferred() || inferredCount >= 5;

		// ticks between the hit and now (hits are analysed a tick or two late)
		int base = (int) Math.round((now - h.ns()) / (50.0 * MS));
		base = Math.max(0, Math.min(base, Math.max(0, t.samples - 8)));

		Eval ev = evaluate(t, ap, vic, vt, vicIsMe, inflate, base);
		Weapon w = t.weaponAt(h.ns());
		double fall = t.fallBlocks(12);
		long hitNs = h.ns();

		// ---- Criticals: mini-hop crit modes hop a fraction of a block and hit on the way down ----
		if (trusted && w != Weapon.MACE && w.isWeapon() && t.samples > base + 3) {
			double hh = t.y(base) - t.groundY;
			boolean mini = !t.ground(base) && hh >= 0.02 && hh <= 0.45 && t.y(base) < t.y(base + 1) - 0.005;
			t.addMini(mini);
			if (t.miniCount >= 6 && t.miniTrue() >= 5) {
				flag(ap, t, Check.CRITICALS, 2.0,
					String.format("%d of last 6 hits landed in a %.2f-block hop (a real jump is 1.25)", t.miniTrue(), hh), h.ns());
				t.miniCount = 0;
			}
		}

		// ---- Reach ----
		if (!ap.isCreative() && trusted) {
			double limit = 3.0 + (w == Weapon.SPEAR ? 1.0 : 0.0);
			double over = ev.bestDist() - limit;
			t.addFar(over > 0.05);
			t.addEdge(over > -0.12);
			if (over > cfg.reachMargin) {
				double weight = over > 1.5 ? 5.0 : over > 0.8 ? 3.5 : 2.0;
				flag(ap, t, Check.REACH, weight,
					String.format("reach %.2f at best-case lag estimate (vanilla %.1f, pings %d/%d)", ev.bestDist(), limit, pa, pv), hitNs);
			} else if (t.edgeCount >= 20 && t.edgeTrue() >= 6) {
				flag(ap, t, Check.REACH, 2.8,
					String.format("%d of last 20 hits at the very edge of vanilla range", t.edgeTrue()), hitNs);
				t.edgeCount = 0;
			} else if (t.farCount >= 5 && t.farTrue() >= 3) {
				flag(ap, t, Check.REACH, 3.0,
					String.format("%d of last %d hits beyond vanilla range", t.farTrue(), t.farCount), hitNs);
				t.farCount = 0;
			}
		}

		// ---- Aim: was the crosshair plausibly on the victim? ----
		int sample = !ev.lenient() ? 2 : (ev.fresh() && ev.edge() ? 1 : 0);
		t.addAim(trusted ? sample : 0);
		if (sample == 2 && trusted) {
			if (w == Weapon.MACE && vicIsMe) {
				flag(ap, t, Check.AUTOMACE, fall >= 1.5 ? 5.0 : 4.0,
					String.format("mace hit on you with crosshair off target (fell %.1f)", fall), hitNs);
			} else if (w == Weapon.MACE && fall >= 1.5) {
				flag(ap, t, Check.AUTOMACE, 4.0, "mace smash with crosshair off target", hitNs);
			} else {
				flag(ap, t, Check.KILLAURA, 2.5, "hit with crosshair off target", hitNs);
			}
		}
		if (t.aimCount >= 6 && t.aimCountOf(2, 6) >= 3) {
			flag(ap, t, Check.KILLAURA, 3.0, "hits off target " + t.aimCountOf(2, 6) + "/6", hitNs);
			t.aimCount = 0;
		} else if (t.aimCount >= 6 && t.aimCountOf(1, 6) >= 5) {
			// crosshair had only just touched the hitbox edge on almost every recent hit. Not reset, so a
			// player who keeps doing it produces a second event on the next hit.
			int n = t.aimCountOf(1, 6);
			flag(ap, t, Check.TRIGGERBOT, n >= 6 ? 4.0 : 3.0, "hits at first crosshair contact " + n + "/6", hitNs);
		}

		// ---- Attribute swap (BossAddon "axeAttributes", Meteor AttributeSwap): hold an axe/spear for 1-3 ticks,
		// switch to the mace and hit within a couple of ticks. The held weapon only matters for its stale attributes. ----
		if (w == Weapon.MACE) {
			PlayerTrack.EquipChange cur = t.changeAtOrBefore(hitNs, 0);
			PlayerTrack.EquipChange prev = t.changeAtOrBefore(hitNs, 1);
			if (cur != null && prev != null && cur.weapon() == Weapon.MACE
				&& (prev.weapon() == Weapon.AXE || prev.weapon() == Weapon.SPEAR)
				&& cur.ns() - prev.ns() <= 200 * MS && hitNs - cur.ns() <= 160 * MS && fall >= 1.5) {
				flag(ap, t, Check.AUTOMACE, 4.0,
					String.format("%s held %dms, then mace, hit %dms later (attribute swap)", prev.weapon(),
						(cur.ns() - prev.ns()) / MS, Math.max(0, hitNs - cur.ns()) / MS), hitNs);
			}
		}

		// ---- Constant aim height: whatever point a cheat aims at, it is the SAME point hit after hit ----
		if (trusted) {
			double[] best = aimFrac(t, ap, vt, vic, base);
			t.addFrac(best == null || best[0] > 0.10 ? Double.NaN : best[1]);
			if (t.frN >= 6) {
				double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
				boolean ok = true;
				for (double f : t.fr) {
					if (Double.isNaN(f)) {
						ok = false;
						break;
					}
					lo = Math.min(lo, f);
					hi = Math.max(hi, f);
				}
				if (ok && hi - lo <= 0.10 && cfg.isEnabled(Check.KILLAURA)) {
					flag(ap, t, Check.KILLAURA, 3.5,
						String.format("same aim height on 6 hits in a row (%.0f%%-%.0f%% of body)", lo * 100, hi * 100), hitNs);
					t.frN = 0;
				}
			}
		}

		// ---- Fixed aim point: kill auras aim at one exact point of the hitbox (Wurst: centre = 50% height,
		// Velaris AutoMace: 65% height, Meteor: body). A human's crosshair wanders over the whole hitbox. ----
		if (trusted) {
			boolean locked = aimLocked(t, ap, vt, vic, base);
			t.addLock(locked);
			if (t.lockCount >= 6 && t.lockTrue(6) >= 5 && cfg.isEnabled(Check.KILLAURA)) {
				flag(ap, t, Check.KILLAURA, t.lockTrue(6) >= 6 ? 4.0 : 2.5,
					"crosshair on one exact body point on " + t.lockTrue(6) + "/6 hits (aim-lock)", hitNs);
				t.lockCount = 0;
			}
		}

		// ---- Multi-target (one swing cannot hit two far-apart entities) ----
		t.victims.removeIf(v -> hitNs - v.ns() > 150 * MS);
		for (PlayerTrack.VictimHit v : t.victims) {
			if (v.id() != vic.getId() && hitNs - v.ns() <= 70 * MS) {
				double d = Math.sqrt(sq(v.x() - vic.getX()) + sq(v.y() - vic.getY()) + sq(v.z() - vic.getZ()));
				if (d > 2.5) {
					flag(ap, t, Check.KILLAURA, 5.0,
						String.format("hit 2 targets %.1f blocks apart within %dms", d, (hitNs - v.ns()) / MS), hitNs);
					break;
				}
			}
		}
		t.victims.add(new PlayerTrack.VictimHit(vic.getId(), vic.getX(), vic.getY(), vic.getZ(), hitNs));

		// ---- Snap to target and back (silent-rotation aura tell): remember, confirm in tick ----
		// The snap shows up in the samples around the hit (displayed rotation is smoothed and arrives late),
		// so measure a window from 2 ticks before to 2 ticks after it, and remember the on-target yaw.
		int snapFrom = Math.max(0, base - 2);
		float travel = t.yawTravel(snapFrom, 5);
		if (travel >= 55f && ev.plausible()) {
			t.flickPending = true;
			t.flickNs = now;
			t.flickYaw = t.yaw(Math.max(0, base - 1));
		}

		// ---- Fake-fall mace (Trouser-Streak "MaceKill" style): movement packets simulate a 22+ block fall while the
		// attacker stands on the ground, so the smash does full damage with no real fall. Measure the damage I took. ----
		if (vicIsMe && w == Weapon.MACE && trusted && fall < 0.5 && ap.onGround() && now - ME.popNs > 2 * SEC) {
			int i0 = Math.min(HP.length - 1, base + 2);
			float before = HP[i0];
			float after = before;
			for (int i = 0; i <= Math.min(HP.length - 1, base + 1); i++) {
				after = Math.min(after, HP[i]);
			}
			if (before - after >= 12.0f) {
				flag(ap, t, Check.AUTOMACE, 4.0,
					String.format("mace hit took %.0f HP with no real fall (fake-fall packets)", before - after), hitNs);
			}
		}

		// ---- Weapon swap combos ----
		long swapNs = t.swapNsFor(hitNs);
		boolean swapSincePrev = swapNs != 0 && swapNs > t.lastHitNs - 8 * MS;
		long swapGap = swapNs == 0 ? Long.MAX_VALUE : Math.max(0, hitNs - swapNs);
		long sinceLast = t.lastHitNs == 0 ? Long.MAX_VALUE : hitNs - t.lastHitNs;
		boolean combo = false;

		if (w == Weapon.MACE && swapSincePrev && swapGap <= 160 * MS && fall >= 1.5) {
			flag(ap, t, Check.AUTOMACE, 3.5,
				String.format("swapped to mace %dms before smash (fell %.1f)", swapGap / MS, fall), hitNs);
			combo = true;
		}
		if (sinceLast <= 150 * MS && t.lastHitWeapon != w && t.lastHitWeapon.isWeapon() && w.isWeapon()) {
			if (t.lastHitWeapon == Weapon.AXE && w == Weapon.MACE) {
				flag(ap, t, Check.STUNSLAM, sinceLast <= 110 * MS ? 4.5 : 3.0,
					String.format("axe -> mace in %dms", sinceLast / MS), hitNs);
			} else if (t.lastHitWeapon == Weapon.SPEAR || w == Weapon.SPEAR) {
				flag(ap, t, Check.LUNGESWAP, 4.0,
					String.format("%s -> %s in %dms", t.lastHitWeapon, w, sinceLast / MS), hitNs);
			} else {
				flag(ap, t, Check.TICKSWAP, 2.0,
					String.format("%s -> %s in %dms", t.lastHitWeapon, w, sinceLast / MS), hitNs);
			}
			combo = true;
		}
		if (!combo && swapSincePrev && swapGap <= 50 * MS && w.isWeapon() && t.lastHitWeapon != w) {
			flag(ap, t, Check.TICKSWAP, 1.2, String.format("swap -> hit in %dms", swapGap / MS), hitNs);
		}

		if (w.isWeapon()) {
			t.lastHitWeapon = w;
			// remember this hit: a quick swap away (sandwich) or axe -> mace follow-up is checked in tickPlayer
			t.postHitNs = hitNs;
			t.postWeapon = w;
			t.postSwapBefore = swapSincePrev && swapGap <= 160 * MS;
			t.postFall = fall;
		}
		// ---- hit rhythm: a trigger bot attacks the moment the cooldown is full, tick after tick ----
		if (trusted && w.isWeapon() && sinceLast != Long.MAX_VALUE) {
			if (sinceLast >= 400 * MS && sinceLast <= 1100 * MS) {
				t.addHitInterval(sinceLast / (50.0 * MS));
				if (t.hitIvCount >= 8) {
					double sd = t.hitIvStdDev();
					if (sd < 0.5) {
						flag(ap, t, Check.TRIGGERBOT, 2.0,
							String.format("hit rhythm too regular (std-dev %.2f ticks over 8 hits)", sd), hitNs);
						t.hitIvCount = 4;
					}
				}
			} else if (sinceLast > 2500 * MS) {
				t.hitIvCount = 0;
			}
		}
		t.lastHitNs = hitNs;
	}

	/**
	 * Distance from the attacker's view ray to the two canonical cheat aim points (50% and 65% of the
	 * victim's height). Rotations are byte-quantised on the network (1.4 deg), so 0.07 blocks is about
	 * the smallest honest tolerance at 2.8+ blocks.
	 */
	/** Closest approach of the view ray to the victim's vertical axis: {distance, height fraction 0..1} or null. */
	private static double[] aimFrac(PlayerTrack a, AbstractClientPlayer ap, PlayerTrack vt, Entity vic, int base) {
		Vec3 eye = posAt(a, ap, 0, base).add(0, a.eyeH, 0);
		Vec3 feet = posAt(vt, vic, 0, base);
		double h = vic.getBbHeight();
		double[] bestRes = null;
		for (int j = -1; j <= 1; j++) {
			Vec3 dir = look(yawAt(a, j, base), pitchAt(a, j, base));
			for (int s = 0; s <= 100; s++) {
				double f = s / 100.0;
				Vec3 pt = new Vec3(feet.x, feet.y + h * f, feet.z);
				Vec3 v = pt.subtract(eye);
				double along = v.dot(dir);
				if (along <= 1.5) {
					continue;
				}
				double d = v.subtract(dir.scale(along)).length();
				if (bestRes == null || d < bestRes[0]) {
					bestRes = new double[] {d, f};
				}
			}
		}
		return bestRes;
	}

	private static boolean aimLocked(PlayerTrack a, AbstractClientPlayer ap, PlayerTrack vt, Entity vic, int base) {
		Vec3 eye = posAt(a, ap, 0, base).add(0, a.eyeH, 0);
		Vec3 feet = posAt(vt, vic, 0, base);
		double h = vic.getBbHeight();
		double[] fractions = {0.5, 0.65};
		for (double fr : fractions) {
			Vec3 pt = new Vec3(feet.x, feet.y + h * fr, feet.z);
			if (pt.distanceTo(eye) < 2.8) {
				return false;
			}
			for (int j = -1; j <= 1; j++) {
				Vec3 dir = look(yawAt(a, j, base), pitchAt(a, j, base));
				Vec3 v = pt.subtract(eye);
				double along = v.dot(dir);
				if (along <= 0) {
					continue;
				}
				double perp = v.subtract(dir.scale(along)).length();
				if (perp <= 0.07) {
					return true;
				}
			}
		}
		return false;
	}

	private static double sq(double v) {
		return v * v;
	}

	// ------------------------------------------------------------------ per-tick work

	public static void tick() {
		Minecraft mc = Minecraft.getInstance();
		ClientLevel lv = mc.level;
		LocalPlayer me = mc.player;
		if (lv == null || me == null) {
			if (!TRACKS.isEmpty() || lastTickNs != 0) {
				reset();
			}
			return;
		}
		long now = Clock.now();
		long prev = lastTickNs;
		lastTickNs = now;
		if (prev != 0 && now - prev > 150 * MS) {
			lagUntil = Math.max(lagUntil, now + 3 * SEC); // client stalled: queued packets arrive bunched
		}
		ClipManager.tick(now);
		tickConfirms(now);

		CheatConfig cfg = CheatConfig.get();
		Autoclip.tick(mc, me, now);
		if (!cfg.cheatclipEnabled) {
			PENDING.clear();
			CONFIRMS.clear();
			return;
		}

		if (++tickCounter % 20 == 0) {
			int mp = ping(me.getUUID());
			if (lastMyPing >= 0 && Math.abs(mp - lastMyPing) >= 80) {
				lagUntil = Math.max(lagUntil, now + 3 * SEC);
			}
			lastMyPing = mp;
		}
		if (lastMyPing > 350) {
			lagUntil = Math.max(lagUntil, now + 2 * SEC);
		}

		// my own samples (used when I'm the victim)
		ME.eyeH = me.getEyeHeight();
		ME.push(me.getX(), me.getY(), me.getZ(), me.getYHeadRot(), me.getXRot(), me.onGround());
		if (me.swinging && me.swingTime == 0) {
			ME.lastSwingNs = now;
		}
		System.arraycopy(HP, 0, HP, 1, HP.length - 1);
		HP[0] = me.getHealth() + me.getAbsorptionAmount();

		for (AbstractClientPlayer p : lv.players()) {
			if (p == me) {
				continue;
			}
			if (!within(mc, p)) {
				PlayerTrack gone = TRACKS.get(p.getId());
				if (gone != null) {
					gone.clearHistory();
				}
				continue;
			}
			PlayerTrack t = track(p);
			if (t != null) {
				tickPlayer(p, t, now);
			}
		}

		inferHurts(lv, me, now);

		// hits are analysed one tick after they arrive so same-tick equipment updates are in
		for (Iterator<Hit> it = PENDING.iterator(); it.hasNext(); ) {
			Hit h = it.next();
			if (now - h.ns() >= 70 * MS) {
				it.remove();
				processHit(h, now);
			} else if (now - h.ns() > 3 * SEC) {
				it.remove();
			}
		}

		if (tickCounter % 200 == 0) {
			TRACKS.entrySet().removeIf(en -> lv.getEntity(en.getKey()) == null);
			MY_TARGETS.values().removeIf(ns -> now - ns > 30 * SEC);
		}
	}

	/**
	 * Fallback for a damage hook that never fires: a rising hurtTime means "took damage this tick"; the attacker is
	 * the nearest player who swung within the last 300 ms. Only used while the damage hook has never fired.
	 */
	private static void inferHurts(ClientLevel lv, LocalPlayer me, long now) {
		boolean hookAlive = HOOKS[4] > 0;
		for (AbstractClientPlayer v : lv.players()) {
			PlayerTrack vt = v == me ? ME : TRACKS.get(v.getId());
			if (vt == null) {
				continue;
			}
			int ht = v.hurtTime;
			boolean rising = ht > vt.lastHurtTime && ht >= 8;
			vt.lastHurtTime = ht;
			if (!rising || hookAlive) {
				continue;
			}
			Long hooked = HOOK_HIT.get(v.getId());
			if (hooked != null && now - hooked < 400 * MS) {
				continue;
			}
			vt.lastHurtNs = now;
			AbstractClientPlayer best = null;
			long bestAge = Long.MAX_VALUE;
			for (AbstractClientPlayer a : lv.players()) {
				PlayerTrack at = a == me ? ME : TRACKS.get(a.getId());
				if (a == v || at == null) {
					continue;
				}
				long age = now - at.lastSwingNs;
				if (at.lastSwingNs != 0 && age <= 300 * MS && a.distanceToSqr(v) <= 49.0 && age < bestAge) {
					best = a;
					bestAge = age;
				}
			}
			if (best != null) {
				inferredCount++;
				registerHit(Minecraft.getInstance(), me, best, v, now, true);
			}
		}
	}

	/**
	 * Smoothed aimbots (WatchNeko "AimX", BossAddon AutoMace "Interpolation" at 60%/tick, Wurst legit aura) turn a fixed
	 * fraction of the remaining angle every tick. A human's turn speed rises and falls irregularly. Needs a run of 4 ticks
	 * with the same ratio, three such runs within 15 s, while fighting.
	 */
	private static void proportionalTurn(AbstractClientPlayer p, PlayerTrack t, long now) {
		if (t.swingsWithin(now, 1500 * MS) < 1) {
			t.propRun = 0;
			t.propLastRatio = Double.NaN;
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) {
			return;
		}
		AbstractClientPlayer tgt = null;
		double bd = 6.5 * 6.5;
		for (AbstractClientPlayer o : mc.level.players()) {
			if (o == p) {
				continue;
			}
			double d = o.distanceToSqr(p);
			if (d < bd) {
				bd = d;
				tgt = o;
			}
		}
		if (tgt == null) {
			t.propRun = 0;
			t.propLastRatio = Double.NaN;
			return;
		}
		double want = Math.toDegrees(Math.atan2(-(tgt.getX() - t.x(1)), tgt.getZ() - t.z(1)));
		float err = PlayerTrack.wrap((float) (want - t.yaw(1)));
		float delta = PlayerTrack.wrap(t.yaw(0) - t.yaw(1));
		if (Math.abs(err) < 3.0f || Math.abs(err) > 150f || delta * err <= 0) {
			if (t.propRun >= 4) {
				episodeDone(p, t, now);
			}
			t.propRun = 0;
			t.propLastRatio = Double.NaN;
			return;
		}
		double r = delta / err;
		if (r >= 0.15 && r <= 0.85 && (Double.isNaN(t.propLastRatio) || Math.abs(r - t.propLastRatio) <= 0.08)) {
			t.propRun++;
		} else {
			if (t.propRun >= 4) {
				episodeDone(p, t, now);
			}
			t.propRun = r >= 0.15 && r <= 0.85 ? 1 : 0;
		}
		t.propLastRatio = r;
	}

	private static void episodeDone(AbstractClientPlayer p, PlayerTrack t, long now) {
		if (t.propEpisodes == 0 || now - t.propFirstNs > 15 * SEC) {
			t.propEpisodes = 0;
			t.propFirstNs = now;
		}
		t.propEpisodes++;
		if (t.propEpisodes >= 3 && CheatConfig.get().isEnabled(Check.KILLAURA)) {
			flag(p, t, Check.KILLAURA, 2.6, "smooth proportional aim tracking (" + t.propEpisodes + " turns, same speed ratio each tick)", now);
			t.propEpisodes = 0;
		}
	}

	/** One-line status for the menu: how many times each observer hook has fired. */
	public static String hookStatus() {
		return String.format("hooks: time %d, swing %d, gear %d, event %d, hit %d | inferred hits %d",
			HOOKS[0], HOOKS[1], HOOKS[2], HOOKS[3], HOOKS[4], inferredCount);
	}

	private static void tickPlayer(AbstractClientPlayer p, PlayerTrack t, long now) {
		t.eyeH = p.getEyeHeight();
		t.push(p.getX(), p.getY(), p.getZ(), p.getYHeadRot(), p.getXRot(), p.onGround());
		if (p.onGround()) {
			t.groundY = p.getY();
		}

		// ---- polling fallbacks: same information as the hooks, so detection still works if a hook never fires ----
		if (p.swinging && p.swingTime == 0 && now - t.lastSwingNs > 40 * MS) {
			onSwing(p.getId(), 0);
		}
		onEquipment(p.getId(), p.getMainHandItem(), p.getOffhandItem());

		proportionalTurn(p, t, now);

		// ---- swap sandwich / axe -> mace follow-up (pending since a recent hit) ----
		if (t.postHitNs != 0) {
			long age = now - t.postHitNs;
			PlayerTrack.EquipChange chg = t.equipAfter(t.postHitNs);
			if (chg != null) {
				long gap = chg.ns() - t.postHitNs;
				if (t.postWeapon == Weapon.AXE && chg.weapon() == Weapon.MACE && gap <= 150 * MS) {
					flag(p, t, Check.STUNSLAM, gap <= 100 * MS ? 4.5 : 3.0,
						String.format("hit with axe, then swapped to mace %dms later", gap / MS), now);
				} else if (t.postSwapBefore && chg.weapon() != t.postWeapon && t.postWeapon.isWeapon() && gap <= 260 * MS) {
					if (t.postWeapon == Weapon.MACE && t.postFall >= 1.0) {
						flag(p, t, Check.AUTOMACE, t.postFall >= 8.0 ? 5.0 : 4.0,
							String.format("swap to mace, smash, swap away %dms later (fell %.1f)", gap / MS, t.postFall), now);
					} else {
						flag(p, t, Check.TICKSWAP, 2.5,
							String.format("swap to %s, hit, swap away %dms later", t.postWeapon, gap / MS), now);
					}
				}
				t.postHitNs = 0;
			} else if (age > 300 * MS) {
				t.postHitNs = 0;
			}
		}

		// ---- snap-to-target-and-back confirmation ----
		if (t.flickPending) {
			if (now - t.flickNs > 450 * MS) {
				t.flickPending = false;
			} else if (Math.abs(PlayerTrack.wrap(t.yaw(0) - t.flickYaw)) >= 55f) {
				t.flickPending = false;
				flag(p, t, Check.KILLAURA, 1.5,
					String.format("snapped to target and back (%.0f deg)", Math.abs(PlayerTrack.wrap(t.yaw(0) - t.flickYaw))), now);
			}
		}

		// ---- anti-knockback: did they move after my hit? ----
		if (t.kbPending && now - t.kbNs >= 200 * MS) {
			t.kbPending = false;
			boolean skip = p.isBlocking() || p.isPassenger() || p.isInWater() || p.isInLava()
				|| p.onClimbable() || p.isFallFlying() || p.isCreative() || p.isSpectator();
			if (!skip) {
				// movement away from me beyond what they were already doing; vanilla knockback adds 0.5+ blocks in 5 ticks
				double ticksGone = Math.max(1.0, (now - t.kbNs) / (50.0 * MS));
				double moved = (p.getX() - t.kbX) * t.kbUx + (p.getZ() - t.kbZ) * t.kbUz - t.kbV0 * ticksGone;
				if (Math.abs(t.kbV0) <= 0.06) { // only judge victims that were not already moving toward/away from me
					t.addKb(moved < 0.15);
				}
				if (t.kbCount >= 6 && t.kbZeroCount() >= 5) {
					flag(p, t, Check.VELOCITY, 3.0, "no knockback from " + t.kbZeroCount() + "/6 of your hits", now);
					t.kbCount = 0;
				}
			}
		}

		boolean exempt = p.isPassenger() || p.isFallFlying() || p.isSpectator() || p.isCreative()
			|| p.isInWater() || p.isInLava() || p.onClimbable() || p.isAutoSpinAttack()
			|| now - t.lastHurtNs < 1500 * MS;

		if (t.samples < 12 || exempt) {
			t.speedStreak = 0;
			if (exempt) {
				t.airTicks = 0;
			}
			return;
		}

		// ---- Speed: net horizontal speed over 10 ticks, only for players that keep touching the ground ----
		double net = t.horiz(0, 10) / 10.0;
		if ((net > 0.62 && t.groundTicks(10) >= 3) || (net > 0.80 && t.groundTicks(10) >= 1)) {
			t.speedStreak++;
			if (t.speedStreak >= 8) {
				flag(p, t, Check.SPEED, 2.0, String.format("%.2f blocks/tick sustained", net), now);
				t.speedStreak = -40;
			}
		} else if (t.speedStreak > 0) {
			t.speedStreak = 0;
		} else if (t.speedStreak < 0) {
			t.speedStreak++;
		}

		// ---- Blink / teleport: still, then several blocks in 4 ticks while staying on the ground ----
		double burst = t.horiz(0, 4);
		double before = t.horiz(5, 10);
		if (burst > 2.4 && before < 0.05 && t.groundTicks(10) >= 8 && now - t.cooldownBlinkNs > 3 * SEC) {
			t.cooldownBlinkNs = now;
			flag(p, t, Check.BLINK, burst > 6 ? 1.5 : 3.0,
				String.format("%.1f blocks in 4 ticks after standing still", burst), now);
		}

		// ---- Fly / hover ----
		if (!p.onGround()) {
			t.airTicks++;
		} else {
			t.airTicks = 0;
		}
		if (t.samples > 21 && t.airTicks >= 30 && Math.abs(t.y(0) - t.y(20)) < 0.05
			&& !p.hasEffect(MobEffects.LEVITATION) && now - t.cooldownFlyNs > 5 * SEC) {
			t.cooldownFlyNs = now;
			flag(p, t, Check.FLY, 2.5, "airborne 1.5s+ without vertical movement", now);
		}

		boolean floaty = p.hasEffect(MobEffects.LEVITATION) || p.hasEffect(MobEffects.SLOW_FALLING);

		// ---- Fly / glide: while airborne, vertical speed must keep dropping by about 0.08 blocks per tick ----
		if (!floaty && t.samples >= 17 && t.airTicks >= 16 && t.groundTicks(16) == 0 && now - t.cooldownFlyNs > 3 * SEC) {
			// four-tick blocks: one late network update shifts a block by at most 1/4, which stays well inside the margin
			double v1 = (t.y(0) - t.y(4)) / 4.0;
			double v2 = (t.y(4) - t.y(8)) / 4.0;
			double v3 = (t.y(8) - t.y(12)) / 4.0;
			double a1 = (v1 - v2) / 4.0;
			double a2 = (v2 - v3) / 4.0;
			double speedH = t.horiz(0, 12) / 12.0;
			boolean hovering = speedH < 0.08 && v1 <= 0.0 && v1 > -0.25; // cobweb / honey slide look like this
			// a bunny-hop whose single landing sample was lost to a late packet looks like one long arc with a sudden re-launch
			boolean relaunch = false;
			for (int i = 0; i <= 8; i += 2) {
				double wNew = (t.y(i) - t.y(i + 2)) / 2.0;
				double wOld = (t.y(i + 2) - t.y(i + 4)) / 2.0;
				if (wNew - wOld > 0.18) {
					relaunch = true;
				}
			}
			if (!relaunch && a1 > -0.015 && a2 > -0.015 && Math.abs(v1) < 0.6 && Math.abs(v2) < 0.6 && !hovering) {
				t.cooldownFlyNs = now;
				flag(p, t, Check.FLY, 2.2,
					String.format("not accelerating downward in the air (vy %.2f, gravity would give %.2f)", v1, a1), now);
			}
		}

		// ---- Step: a whole block in one tick, then level ground ----
		if (t.samples >= 4 && t.ground(2) && t.ground(0)) {
			double rise = t.y(1) - t.y(2);
			if (rise >= 0.75 && rise <= 1.6 && Math.abs(t.y(0) - t.y(1)) < 0.12 && t.horiz(1, 2) < 1.5) {
				System.arraycopy(t.stepNs, 1, t.stepNs, 0, t.stepNs.length - 1);
				t.stepNs[t.stepNs.length - 1] = now;
				t.stepN = Math.min(t.stepN + 1, t.stepNs.length);
				if (t.stepN >= 3 && now - t.stepNs[0] <= 8 * SEC && now - t.cooldownStepNs > 4 * SEC) {
					t.cooldownStepNs = now;
					t.stepN = 0;
					flag(p, t, Check.STEP, 2.2, String.format("stepped up %.2f blocks in one tick, 3 times in 8s", rise), now);
				}
			}
		}

		// ---- NoSlow: using an item slows movement to ~30%, so running speed while eating is not vanilla ----
		if (p.isUsingItem() && !p.isBlocking()) {
			t.useTicks++;
		} else {
			t.useTicks = 0;
		}
		if (t.useTicks >= 10 && t.groundTicks(8) >= 6 && t.horiz(0, 8) / 8.0 > 0.16 && now - t.cooldownNoSlowNs > 4 * SEC) {
			t.cooldownNoSlowNs = now;
			flag(p, t, Check.NOSLOW, 2.4,
				String.format("%.2f blocks/tick while using an item (vanilla about 0.07)", t.horiz(0, 8) / 8.0), now);
		}

		// ---- Air strafe: horizontal velocity turns at full speed in mid-air (vanilla air control is ~0.02/tick) ----
		if (t.airTicks >= 7 && t.groundTicks(7) == 0 && t.samples >= 8) {
			double ax = (t.x(0) - t.x(2)) / 2.0, az = (t.z(0) - t.z(2)) / 2.0;
			double bx = (t.x(2) - t.x(4)) / 2.0, bz = (t.z(2) - t.z(4)) / 2.0;
			double sa = Math.hypot(ax, az), sb = Math.hypot(bx, bz);
			double dv = Math.hypot(ax - bx, az - bz);
			if (sa >= 0.2 && sb >= 0.2 && dv > 0.16 && sa / sb > 0.85 && sa / sb < 1.2) {
				t.strafeStreak++;
			} else {
				t.strafeStreak = 0;
			}
			if (t.strafeStreak >= 2 && now - t.cooldownStrafeNs > 3 * SEC) {
				t.cooldownStrafeNs = now;
				t.strafeStreak = 0;
				flag(p, t, Check.STRAFE, 2.6, String.format("turned %.2f blocks/tick sideways in mid-air", dv), now);
			}
		} else {
			t.strafeStreak = 0;
		}
	}

	// ------------------------------------------------------------------ scoring and alert

	private static void flag(AbstractClientPlayer p, PlayerTrack t, Check check, double weight, String detail, long now) {
		CheatConfig cfg = CheatConfig.get();
		if (!cfg.isEnabled(check)) {
			return;
		}
		if (lagSuspect(now)) {
			return; // timing and geometry are unreliable right now
		}
		int pg = ping(p.getUUID());
		double w = weight;
		if (pg > 400) {
			w *= 0.6;
		}

		if (cfg.debug) {
			com.cheatclip.Log.info(String.format("[CC debug] %s %s +%.1f: %s", t.name, check.label, w, detail));
		}

		ReplayRecorder.event(ReplayData.FLAG, p.getId(), -1, (float) w, check.label + ": " + detail);
		t.events.add(new PlayerTrack.Event(now, check, w, detail));
		t.events.removeIf(e -> now - e.ns() > 120 * SEC);

		if (tps < cfg.minTps) {
			return;
		}
		if (now - t.lastClipNs < cfg.cooldownSeconds * SEC) {
			return;
		}

		double[] thresholds = {7.5, 5.0, 3.5};
		double threshold = thresholds[Math.max(0, Math.min(2, cfg.sensitivity))];

		double score = 0;
		int recent = 0;
		double strongest = 0;
		for (PlayerTrack.Event e : t.events) {
			double age = (now - e.ns()) / (double) SEC;
			double ew = e.weight() / (1.0 + 0.2 * cfg.biasOf(e.check()));
			score += ew * Math.pow(0.5, age / 25.0);
			if (age <= 30) {
				recent++;
			}
			if (age <= 5) {
				strongest = Math.max(strongest, ew);
			}
		}
		boolean enough = (recent >= 2 && score >= threshold) || strongest >= 5.0;
		if (!enough) {
			return;
		}
		trigger(p, t, now);
	}

	private static void trigger(AbstractClientPlayer p, PlayerTrack t, long now) {
		CheatConfig cfg = CheatConfig.get();
		t.lastClipNs = now;

		Map<Check, Integer> counts = new LinkedHashMap<>();
		List<String> details = new ArrayList<>();
		for (PlayerTrack.Event e : t.events) {
			if (now - e.ns() <= 30 * SEC) {
				counts.merge(e.check(), 1, Integer::sum);
				details.add(e.check().label + ": " + e.detail());
			}
		}
		List<String> checkNames = new ArrayList<>();
		StringBuilder summary = new StringBuilder();
		for (Map.Entry<Check, Integer> en : counts.entrySet()) {
			checkNames.add(en.getKey().label);
			if (summary.length() > 0) {
				summary.append(", ");
			}
			summary.append(en.getKey().label);
			if (en.getValue() > 1) {
				summary.append(" x").append(en.getValue());
			}
		}
		List<String> lastDetails = details.subList(Math.max(0, details.size() - 4), details.size());

		Confirm c = new Confirm(p.getId(), p.getUUID(), t, now, summary.toString(), checkNames, new ArrayList<>(lastDetails));
		if (!cfg.confirmWithPingTps) {
			complete(c, now, true);
			return;
		}
		CONFIRMS.removeIf(o -> o.playerId == c.playerId);
		CONFIRMS.add(c);
		c.sample(now);
	}

	// ------------------------------------------------------------------ ping + TPS confirmation

	/** A suspicion that must be confirmed against ping and server TPS before a clip is saved. */
	private static final class Confirm {
		final int playerId;
		final UUID uuid;
		final PlayerTrack t;
		final long startNs;
		final String summary;
		final List<String> checks;
		final List<String> details;
		int minTheirPing = Integer.MAX_VALUE, maxTheirPing = -1, minMyPing = Integer.MAX_VALUE, maxMyPing = -1;
		double minTps = 20.0;
		long lastSampleNs;

		Confirm(int playerId, UUID uuid, PlayerTrack t, long startNs, String summary, List<String> checks, List<String> details) {
			this.playerId = playerId;
			this.uuid = uuid;
			this.t = t;
			this.startNs = startNs;
			this.summary = summary;
			this.checks = checks;
			this.details = details;
		}

		void sample(long now) {
			lastSampleNs = now;
			int tp = ping(uuid);
			Minecraft mc = Minecraft.getInstance();
			int mp = mc.player == null ? 0 : ping(mc.player.getUUID());
			minTheirPing = Math.min(minTheirPing, tp);
			maxTheirPing = Math.max(maxTheirPing, tp);
			minMyPing = Math.min(minMyPing, mp);
			maxMyPing = Math.max(maxMyPing, mp);
			minTps = Math.min(minTps, tps);
		}

		/** null = fine, otherwise the reason it is not trustworthy. */
		String problem(CheatConfig cfg, long now) {
			if (minTps < cfg.minTps) {
				return String.format("server TPS dropped to %.1f", minTps);
			}
			if (maxTheirPing > cfg.maxPingMs) {
				return "their ping too high (" + maxTheirPing + "ms)";
			}
			if (maxMyPing > cfg.maxPingMs) {
				return "your ping too high (" + maxMyPing + "ms)";
			}
			if (maxTheirPing - minTheirPing >= 100) {
				return "their ping unstable (" + minTheirPing + "-" + maxTheirPing + "ms)";
			}
			if (maxMyPing - minMyPing >= 100) {
				return "your ping unstable (" + minMyPing + "-" + maxMyPing + "ms)";
			}
			if (lagSuspect(now)) {
				return "lag spike while confirming";
			}
			return null;
		}
	}

	private static final List<Confirm> CONFIRMS = new ArrayList<>();

	/** Runs every client tick: samples ping/TPS, then confirms or discards each pending suspicion. */
	private static void tickConfirms(long now) {
		CheatConfig cfg = CheatConfig.get();
		for (Iterator<Confirm> it = CONFIRMS.iterator(); it.hasNext(); ) {
			Confirm c = it.next();
			if (now - c.lastSampleNs >= 250 * MS) {
				c.sample(now);
			}
			long age = now - c.startNs;
			if (age < cfg.confirmSeconds * SEC) {
				continue;
			}
			String problem = c.problem(cfg, now);
			if (problem == null) {
				it.remove();
				complete(c, now, true);
			} else if (age >= (cfg.confirmSeconds + 6) * SEC) {
				it.remove();
				complete(c, now, false);
				if (cfg.debug) {
					com.cheatclip.Log.info("[CC debug] " + c.t.name + " flag NOT confirmed: " + problem + " - clip discarded");
				}
			}
		}
	}

	private static void complete(Confirm c, long now, boolean confirmed) {
		CheatConfig cfg = CheatConfig.get();
		PlayerTrack t = c.t;
		String summary = c.summary;
		List<String> checkNames = c.checks;
		List<String> lastDetails = c.details;
		Minecraft mc = Minecraft.getInstance();
		if (!confirmed) {
			t.lastClipNs = now - (cfg.cooldownSeconds - 10L) * SEC; // allow a re-check soon
			return;
		}
		int theirPing = ping(c.uuid);
		int myPing = mc.player == null ? 0 : ping(mc.player.getUUID());
		ClipManager.request(t.name, summary, checkNames, lastDetails, theirPing, myPing, tps);
		CLIPS++;
	}
}
