package com.cheatclip.detect;

import com.cheatclip.clip.ClipManager;
import com.cheatclip.config.CheatConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Autoclip: saves a clip when YOU do something worth keeping - a kill, a long sword combo, a crit chain, a totem pop on
 * your opponent, a clutch or multi kill, a mace smash. Every trigger can be switched off or tuned in the Autoclip menu.
 * Nothing here looks at other players' behaviour; it only follows your own hits, so it never blames anyone.
 *
 * Fed by the same observers as the detector (Engine.registerHit for your hits, Engine.onEntityEvent for pops and
 * deaths) plus one call per client tick.
 */
public final class Autoclip {
	private static final long MS = 1_000_000L;
	private static final long SEC = 1_000_000_000L;
	private static final long COMBO_GAP = 1500 * MS; // a combo continues while hits land this close together
	private static final long CRIT_GAP = 2500 * MS; // crit hits are slower (you have to fall between them)
	private static final int HIST = 8;

	/** Clips requested by Autoclip (tests read this; the player only sees the "Clip saved" pop-up). */
	public static int CLIPS;
	public static String lastKind = "";
	public static final List<String> KINDS = new ArrayList<>();

	/** victim id -> when I last hit them */
	private static final Map<Integer, Long> LAST_HIT = new HashMap<>();
	private static final Map<Integer, List<Long>> POPS = new HashMap<>();
	private static final Map<Integer, Long> KILLED = new HashMap<>();
	private static final List<Long> KILLS = new ArrayList<>();

	private static int comboTarget = -1, comboCount;
	private static String comboName = "";
	private static long comboLast;
	private static int critTarget = -1, critCount;
	private static String critName = "";
	private static long critLast;

	private static long lastFire;

	// my own state, newest first: falling-in-air (crit-ready), sprinting, fall distance
	private static final boolean[] AIR = new boolean[HIST];
	private static final boolean[] SPRINT = new boolean[HIST];
	private static final double[] FALL = new double[HIST];
	private static float prevHp = -1;
	private static long lastSwingNs;
	private static final Map<Integer, Integer> HURT = new HashMap<>();

	private Autoclip() {}

	public static void reset() {
		CLIPS = 0;
		lastKind = "";
		KINDS.clear();
		LAST_HIT.clear();
		POPS.clear();
		KILLED.clear();
		KILLS.clear();
		HURT.clear();
		clearStreaks();
		lastFire = 0;
		prevHp = -1;
		lastSwingNs = 0;
		java.util.Arrays.fill(AIR, false);
		java.util.Arrays.fill(SPRINT, false);
		java.util.Arrays.fill(FALL, 0);
	}

	private static void clearStreaks() {
		comboTarget = -1;
		comboCount = 0;
		critTarget = -1;
		critCount = 0;
	}

	// ------------------------------------------------------------------ events

	/** I landed a melee hit on {@code victim}. Called for every hit, from the damage hook or the hurt-time fallback. */
	public static void onMyHit(Minecraft mc, LocalPlayer me, Entity victim, long now) {
		CheatConfig cfg = CheatConfig.get();
		if (!cfg.autoclipEnabled || !(victim instanceof AbstractClientPlayer vp) || vp == me) {
			return;
		}
		int id = vp.getId();
		String name = vp.getName().getString();
		LAST_HIT.put(id, now);
		Weapon w = Weapon.of(me.getMainHandItem());

		// ---- sword combo ----
		if (cfg.autoCombo) {
			if (cfg.comboSwordOnly && w != Weapon.SWORD) {
				endCombo(now);
			} else {
				if (comboTarget == id && now - comboLast <= COMBO_GAP) {
					comboCount++;
				} else {
					endCombo(now);
					comboTarget = id;
					comboCount = 1;
				}
				comboLast = now;
				comboName = name;
			}
		}

		// ---- crit chain / mace smash: judged on how I was moving when the swing was made (one ping ago) ----
		int idx = Math.max(0, Math.min(5, Engine.ping(me.getUUID()) / 50));
		boolean crit = AIR[idx] && !SPRINT[idx + 1] && !SPRINT[idx + 2];
		if (cfg.autoCrit) {
			if (crit) {
				if (critTarget == id && now - critLast <= CRIT_GAP) {
					critCount++;
				} else {
					endCrit(now);
					critTarget = id;
					critCount = 1;
				}
				critLast = now;
				critName = name;
			} else if (critTarget == id) {
				endCrit(now); // a normal hit breaks the chain
			}
		}
		if (cfg.autoMace && w == Weapon.MACE && FALL[idx] >= cfg.maceFall) {
			fire("mace", name, String.format("mace smash after a %.0f block fall", FALL[idx]), false, now);
		}
	}

	/** Entity event from the game: 35 = totem popped, 3 = died. */
	public static void onEvent(Entity entity, byte event, long now) {
		CheatConfig cfg = CheatConfig.get();
		if (!cfg.autoclipEnabled || !(entity instanceof AbstractClientPlayer vp)) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (vp == mc.player) {
			return;
		}
		Long hit = LAST_HIT.get(vp.getId());
		if (event == 35 && cfg.autoPop && hit != null && now - hit < 15 * SEC) {
			List<Long> pops = POPS.computeIfAbsent(vp.getId(), k -> new ArrayList<>());
			pops.removeIf(t -> now - t > 20 * SEC);
			pops.add(now);
			if (pops.size() >= cfg.popsNeeded) {
				String n = vp.getName().getString();
				pops.clear();
				fire("pop", n, cfg.popsNeeded > 1 ? "totem popped " + cfg.popsNeeded + " times" : "totem pop", false, now);
			}
		} else if (event == 3 && hit != null && now - hit < 4 * SEC) {
			onKill(mc, vp, now);
		}
	}

	private static void onKill(Minecraft mc, AbstractClientPlayer victim, long now) {
		CheatConfig cfg = CheatConfig.get();
		Long done = KILLED.get(victim.getId());
		if (done != null && now - done < 5 * SEC) {
			return;
		}
		KILLED.put(victim.getId(), now);
		LAST_HIT.remove(victim.getId());
		String name = victim.getName().getString();

		String note = "";
		if (victim.getId() == comboTarget && cfg.autoCombo && comboCount > cfg.comboMoreThan) {
			note = " after a " + comboCount + "-hit combo";
		} else if (victim.getId() == critTarget && cfg.autoCrit && critCount >= cfg.critChain) {
			note = " after a " + critCount + "-crit chain";
		}
		clearStreaks(); // the kill clip covers the streak, so it does not get a second clip

		KILLS.removeIf(t -> now - t > 30 * SEC);
		KILLS.add(now);
		LocalPlayer me = mc.player;
		float hp = me == null ? 20f : me.getHealth() + me.getAbsorptionAmount();

		String kind = "kill";
		String text = "kill";
		boolean wanted = cfg.autoKill;
		if (cfg.autoClutch && hp <= cfg.clutchHp) {
			kind = "clutch";
			text = String.format("clutch kill at %.1f hearts", hp / 2f);
			wanted = true;
		}
		if (cfg.autoMulti && KILLS.size() >= 2) {
			kind = "multi";
			text = KILLS.size() == 2 ? "double kill" : KILLS.size() == 3 ? "triple kill" : KILLS.size() + " kills in a row";
			wanted = true;
		}
		if (wanted) {
			fire(kind, name, text + note, true, now);
		}
	}

	private static void endCombo(long now) {
		CheatConfig cfg = CheatConfig.get();
		if (comboCount > cfg.comboMoreThan && cfg.autoCombo) {
			fire("combo", comboName, comboCount + "-hit sword combo", false, now);
		}
		comboTarget = -1;
		comboCount = 0;
	}

	private static void endCrit(long now) {
		CheatConfig cfg = CheatConfig.get();
		if (critCount >= cfg.critChain && cfg.autoCrit) {
			fire("crit", critName, critCount + " crits in a row", false, now);
		}
		critTarget = -1;
		critCount = 0;
	}

	// ------------------------------------------------------------------ per tick

	public static void tick(Minecraft mc, LocalPlayer me, long now) {
		CheatConfig cfg = CheatConfig.get();
		if (!cfg.autoclipEnabled) {
			if (!LAST_HIT.isEmpty() || comboCount > 0 || critCount > 0) {
				LAST_HIT.clear();
				POPS.clear();
				clearStreaks();
			}
			return;
		}
		ClientLevel lv = mc.level;

		// my own movement state, newest first
		System.arraycopy(AIR, 0, AIR, 1, HIST - 1);
		System.arraycopy(SPRINT, 0, SPRINT, 1, HIST - 1);
		System.arraycopy(FALL, 0, FALL, 1, HIST - 1);
		AIR[0] = me.fallDistance > 0 && !me.onGround() && !me.onClimbable() && !me.isInWater()
			&& !me.hasEffect(MobEffects.BLINDNESS) && !me.isPassenger();
		SPRINT[0] = me.isSprinting();
		FALL[0] = me.fallDistance;
		if (me.swinging && me.swingTime == 0) {
			lastSwingNs = now;
		}

		// the opponent hit me back -> the combo / chain is over
		float hp = me.getHealth() + me.getAbsorptionAmount();
		if (prevHp >= 0 && hp < prevHp - 0.01f) {
			if (comboTarget >= 0 && near(lv, me, comboTarget, 6.0)) {
				endCombo(now);
			}
			if (critTarget >= 0 && near(lv, me, critTarget, 6.0)) {
				endCrit(now);
			}
		}
		prevHp = hp;

		if (comboCount > 0 && now - comboLast > COMBO_GAP) {
			endCombo(now);
		}
		if (critCount > 0 && now - critLast > CRIT_GAP) {
			endCrit(now);
		}

		// death by polling (the death event is the main route, this catches a missed one)
		if (!LAST_HIT.isEmpty()) {
			List<Integer> gone = null;
			for (Map.Entry<Integer, Long> en : LAST_HIT.entrySet()) {
				if (now - en.getValue() > 4 * SEC) {
					(gone = gone == null ? new ArrayList<>() : gone).add(en.getKey());
					continue;
				}
				Entity e = lv.getEntity(en.getKey());
				if (e instanceof AbstractClientPlayer vp && vp.getHealth() <= 0f) {
					(gone = gone == null ? new ArrayList<>() : gone).add(en.getKey());
					onKill(mc, vp, now);
				}
			}
			if (gone != null) {
				for (int id : gone) {
					LAST_HIT.remove(id);
				}
			}
		}

		// Fallback when the damage hook never fires and the detector is off: a rising hurtTime on a player near me
		// right after my own swing is my hit. (With the detector on, Engine.inferHurts already does this.)
		if (!cfg.cheatclipEnabled && Engine.HOOKS[4] == 0) {
			for (AbstractClientPlayer p : lv.players()) {
				if (p == me) {
					continue;
				}
				int ht = p.hurtTime;
				int old = HURT.getOrDefault(p.getId(), 0);
				HURT.put(p.getId(), ht);
				if (ht >= 8 && ht > old && lastSwingNs != 0 && now - lastSwingNs <= 300 * MS
					&& me.distanceToSqr(p) <= 36.0) {
					onMyHit(mc, me, p, now);
				}
			}
		}
		if (tickEvery(now)) {
			POPS.values().removeIf(l -> l.isEmpty());
			KILLED.values().removeIf(t -> now - t > 30 * SEC);
		}
	}

	private static long lastClean;

	private static boolean tickEvery(long now) {
		if (now - lastClean > 10 * SEC) {
			lastClean = now;
			return true;
		}
		return false;
	}

	private static boolean near(ClientLevel lv, LocalPlayer me, int id, double r) {
		Entity e = lv.getEntity(id);
		return e != null && e.distanceToSqr(me) <= r * r;
	}

	// ------------------------------------------------------------------ output

	/**
	 * @param ignoreCooldown kills are not held back by the cooldown (only by a short gap so one kill is one clip)
	 */
	private static void fire(String kind, String player, String text, boolean ignoreCooldown, long now) {
		CheatConfig cfg = CheatConfig.get();
		long gap = ignoreCooldown ? Math.max(3, cfg.postRollSeconds + 1) * SEC : cfg.autoCooldownSeconds * SEC;
		if (lastFire != 0 && now - lastFire < gap) {
			return;
		}
		lastFire = now;
		CLIPS++;
		lastKind = kind;
		KINDS.add(kind);
		Minecraft mc = Minecraft.getInstance();
		int myPing = mc.player == null ? 0 : Engine.ping(mc.player.getUUID());
		ClipManager.request("autoclip", player, "Autoclip: " + text, List.of("autoclip:" + kind),
			List.of(text), 0, myPing, Engine.tps());
	}
}
