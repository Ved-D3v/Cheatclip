import com.cheatclip.config.CheatConfig;
import com.cheatclip.detect.Engine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Random;

public class SimTest {
	static Minecraft mc = Minecraft.getInstance();
	static LocalPlayer me;
	static ClientLevel lv;
	static ClientPacketListener conn;
	static int pass, fail;

	static AbstractClientPlayer mk(int id, String name) {
		AbstractClientPlayer p = new AbstractClientPlayer();
		p.id = id; p.name = name;
		lv.entities.put(id, p); lv.players.add(p);
		conn.infos.put(p.uuid, new PlayerInfo());
		return p;
	}

	static void setup() {
		Engine.reset();
		com.cheatclip.Log.sink = line -> { if (me != null) me.messages.add(line); };
		CheatConfig c = CheatConfig.get();
		c.cheatclipEnabled = true; c.autoclipEnabled = false; c.debug = true; c.involvedOnly = true; c.sensitivity = 1; c.cooldownSeconds = 60; c.confirmWithPingTps = false; c.minTps = 16.0; c.maxPingMs = 400;
		lv = new ClientLevel(); conn = new ClientPacketListener();
		mc.level = lv; mc.connection = conn;
		me = new LocalPlayer(); me.id = 1; me.name = "Me";
		lv.entities.put(1, me); lv.players.add(me);
		conn.infos.put(me.uuid, new PlayerInfo());
		mc.player = me;
		me.teleportNoOld(0, 0, 0);
	}

	static long fakeNs = 1_000_000_000L;
	static void sleepMs(long ms) { fakeNs += ms * 1_000_000L; }
	static void tick() throws Exception { sleepMs(50); Engine.tick(); }

	static void face(AbstractClientPlayer a, double tx, double ty, double tz) {
		double dx = tx - a.getX(), dz = tz - a.getZ(), dy = ty - (a.getY() + a.eyeH);
		double n = Math.sqrt(dx * dx + dy * dy + dz * dz);
		a.headYaw = (float) (-Math.toDegrees(Math.atan2(dx, dz)));
		a.xRot = (float) (-Math.toDegrees(Math.asin(dy / n)));
	}

	static boolean triggered() { return Engine.CLIPS > 0; }
	static boolean has(String s) { return me.messages.stream().anyMatch(m -> m.contains(s)); }
	static long flags() { return me.messages.stream().filter(m -> m.startsWith("[CC debug]")).count(); }

	static void report(String name, boolean ok, String extra) {
		System.out.println((ok ? "PASS " : "FAIL ") + name + "  " + extra);
		if (ok) pass++; else fail++;
	}

	static void dump() { me.messages.forEach(m -> System.out.println("      | " + m)); }

	static double PlayerTrack_wrap(double d) { d %= 360; if (d >= 180) d -= 360; if (d < -180) d += 360; return d; }
	static ItemStack item(String p) { return new ItemStack(new Item(p)); }
	static AbstractClientPlayer who(int id) { return (AbstractClientPlayer) lv.entities.get(id); }
	/** Change the held item the way the game does (entity state first, then the hook fires). */
	static void equip(int id, String name) { who(id).mainHand = item(name); Engine.onEquipment(id, who(id).mainHand, null); }
	static void offhand(int id, ItemStack st) { who(id).offHand = st; Engine.onEquipment(id, null, st); }

	// ---------------------------------------------------------------- legit fights
	static void legit(String name, long seed, boolean sloppy, int ticks) throws Exception {
		setup();
		AbstractClientPlayer a = mk(2, "Legit");
		Random r = new Random(seed);
		int offLeft = 0; int nextHit = 12; boolean hitOnReacquire = false;
		for (int tk = 0; tk < ticks; tk++) {
			double ang = tk * 0.09 + seed;
			double x = 1.1 * Math.sin(ang), z = 2.5 + 0.35 * Math.sin(ang * 0.7);
			a.setPos(x, 0, z);
			face(a, 0, 0.9, 0);
			boolean doHit = false;
			if (sloppy) {
				a.headYaw += (float) (r.nextGaussian() * 3.0); a.xRot += (float) (r.nextGaussian() * 3.0);
				if (offLeft > 0) { a.headYaw += 20f; offLeft--; if (offLeft == 0 && r.nextDouble() < 0.6) doHit = true; }
				else if (r.nextDouble() < 0.04) offLeft = 4 + r.nextInt(3);
			} else {
				a.headYaw += (float) (r.nextGaussian() * 2.5); a.xRot += (float) (r.nextGaussian() * 2.5);
			}
			if (tk >= nextHit && offLeft == 0) { doHit = true; nextHit = tk + 9 + r.nextInt(6); }
			if (doHit) Engine.onDamage(1, 2, 2);
			tick();
		}
		boolean ok = !triggered();
		report(name, ok, "(no clip expected; raw flags=" + flags() + ")");
		if (!ok || flags() > 0) dump();
	}

	public static void main(String[] args) throws Exception {
		com.cheatclip.detect.Clock.use(() -> fakeNs);
		// ---- legit baseline
		boolean only = System.getenv("ONLY") != null;
		if (!only) legit("legit: perfect tracker, 25 hits", 1, false, 330);
		if (!only) for (long s = 11; s <= 16; s++) legit("legit: sloppy human flicks+noise seed " + s, s, true, 330);

		// ---- reach
		{
			setup(); AbstractClientPlayer a = mk(2, "ReachHack");
			for (int tk = 0; tk < 60; tk++) { a.setPos(0, 0, 4.6); face(a, 0, 0.9, 0); if (tk == 15 || tk == 30 || tk == 45) Engine.onDamage(1, 2, 2); tick(); }
			report("reach 4.3 blocks (3 hits) triggers clip", triggered() && has("reach"), "");
			if (!triggered()) dump();
		}
		{
			setup(); AbstractClientPlayer a = mk(2, "SubtleReach");
			for (int tk = 0; tk < 110; tk++) { a.setPos(0, 0, 3.85); face(a, 0, 0.9, 0); if (tk > 10 && tk % 14 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("subtle reach 3.55 blocks triggers within ~7 hits", triggered(), "flags=" + flags());
			if (!triggered()) dump();
		}
		{
			setup(); AbstractClientPlayer a = mk(2, "MaxLegit"); Random nr = new Random(5);
			for (int tk = 0; tk < 110; tk++) { a.setPos(0, 0, 3.3); face(a, 0, 0.9, 0); a.headYaw += (float) (nr.nextGaussian() * 2.5); a.xRot += (float) (nr.nextGaussian() * 2.5); if (tk > 10 && tk % 14 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("hits at exactly vanilla max range 3.0 never flag", !triggered() && flags() == 0, "flags=" + flags());
			if (flags() > 0) dump();
		}
		{ // moving fast toward victim: displayed positions lag, legit hit at range
			setup(); AbstractClientPlayer a = mk(2, "Chaser");
			for (int tk = 0; tk < 60; tk++) { double z = Math.max(3.1, 6.0 - tk * 0.25); a.setPos(0, 0, z); face(a, 0, 0.9, 0); if (tk > 12 && tk % 12 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("approaching hits near vanilla range don't flag reach", !has("reach"), "flags=" + flags());
			if (has("reach")) dump();
		}

		// ---- ping + TPS confirmation
		for (int mode = 0; mode < 4; mode++) {
			setup(); CheatConfig.get().confirmWithPingTps = true;
			AbstractClientPlayer a = mk(2, "Confirm" + mode);
			if (mode == 1) conn.infos.get(a.uuid).latency = 900;      // suspect ping far too high
			if (mode == 2) CheatConfig.get().minTps = 25.0;           // server TPS "too low"
			for (int tk = 0; tk < 130; tk++) {
				a.setPos(0, 0, 4.6); face(a, 0, 0.9, 0);
				if (mode == 3 && tk == 70) conn.infos.get(a.uuid).latency = 40;
				if (mode == 3 && tk == 75) conn.infos.get(a.uuid).latency = 400;
				if (tk == 15 || tk == 30 || tk == 45) Engine.onDamage(1, 2, 2);
				if (mode == 3 && tk < 70) { conn.infos.get(a.uuid).latency = (tk % 2 == 0) ? 20 : 220; }
				tick();
			}
			boolean ok = (mode == 0) ? triggered() : !triggered();
			String[] names = {"stable ping + healthy TPS: clip confirmed", "ping 900ms: clip NOT confirmed",
				"TPS below minimum: clip NOT confirmed", "jittery ping (20-220ms): clip NOT confirmed"};
			report(names[mode], ok, "");
		}

		// ---- behaviours taken from the cheat sources ----
		{ // Wurst Killaura: server-side rotation = exact hitbox centre (50% height) on every attack
			setup(); AbstractClientPlayer a = mk(2, "WurstAura");
			for (int tk = 0; tk < 300; tk++) { double ang = tk * 0.09; a.setPos(1.0 * Math.sin(ang), 0, 3.2 + 0.3 * Math.sin(ang * 0.7)); face(a, 0, 0.9, 0); if (tk > 10 && tk % 13 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("Wurst-style aim at exact hitbox centre is flagged (aim-lock)", triggered() && has("exact body point"), "");
			if (!triggered()) dump();
		}
		{ // Velaris AutoMace aim point: 65% of the target height
			setup(); AbstractClientPlayer a = mk(2, "VelarisAim");
			for (int tk = 0; tk < 300; tk++) { double ang = tk * 0.09; a.setPos(1.0 * Math.sin(ang), 0, 3.2 + 0.3 * Math.sin(ang * 0.7)); face(a, 0, 1.17, 0); if (tk > 10 && tk % 13 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("Velaris-style aim at 65% height is flagged (aim-lock)", triggered() && has("exact body point"), "");
			if (!triggered()) dump();
		}
		{ // Meteor AttributeSwap / Velaris AutoMace: swap to mace, hit next tick, swap back 2 ticks later (repeated)
			setup(); AbstractClientPlayer a = mk(2, "SwapSandwich");
			equip(2, "diamond_sword");
			for (int tk = 0; tk < 120; tk++) {
				boolean fall = tk % 40 >= 20 && tk % 40 < 29;
				a.setPos(0, fall ? 9 - (tk % 40 - 20) * 0.9 : 0.5, 2.5); face(a, 0.3 * Math.sin(tk * 0.5), 1.0, 0);
				if (tk % 40 == 26) equip(2, "mace");
				if (tk % 40 == 27) Engine.onDamage(1, 2, 2);
				if (tk % 40 == 29) equip(2, "diamond_sword");
				tick();
			}
			report("swap to mace -> smash -> swap back (sandwich) flagged as automace", triggered() && (has("swap away") || has("swapped to mace")), "");
			if (!triggered()) dump();
		}
		{ // stun slam: axe hit, then mace swap within ~80ms, no second hit needed
			setup(); AbstractClientPlayer a = mk(2, "StunSwap");
			equip(2, "netherite_axe");
			for (int tk = 0; tk < 120; tk++) {
				a.setPos(0, 0, 2.5); face(a, 0.2 * Math.sin(tk * 0.4), 1.0, 0);
				if (tk % 50 == 20) Engine.onDamage(1, 2, 2);
				if (tk % 50 == 21) equip(2, "mace");
				if (tk % 50 == 30) equip(2, "netherite_axe");
				tick();
			}
			report("axe hit then quick swap to mace flagged as stun slam", has("swapped to mace") || has("then swapped"), "");
			if (!has("then swapped")) dump();
		}
		{ // hooks dead: swings + hurtTime polling only. Reach hits must still be caught once the fallback is trusted.
			setup(); AbstractClientPlayer a = mk(2, "NoHooks");
			for (int tk = 0; tk < 200; tk++) {
				a.setPos(0, 0, 4.6); face(a, 0, 0.9, 0);
				me.hurtTime = Math.max(0, me.hurtTime - 1);
				a.swinging = false;
				if (tk > 10 && tk % 14 == 0) { a.swinging = true; a.swingTime = 0; me.hurtTime = 10; }
				if (tk == 20) a.mainHand = item("diamond_sword");
				tick();
			}
			report("with every hook dead, polling still catches reach hits", triggered() && has("reach"), Engine.hookStatus());
			if (!triggered()) dump();
		}

		{ // Aegis-style silent mace: 50-100ms state steps, dive from 11+ blocks
			setup(); AbstractClientPlayer a = mk(2, "AegisMace");
			equip(2, "diamond_sword");
			for (int tk = 0; tk < 120; tk++) {
				int m = tk % 40; boolean fall = m >= 20 && m < 29;
				a.setPos(0, fall ? 18 - (m - 20) * 1.6 : 0.5, 2.5); face(a, 0.3 * Math.sin(tk * 0.5), 1.0, 0);
				if (m == 25) equip(2, "mace");
				if (m == 27) Engine.onDamage(1, 2, 2);
				if (m == 29) equip(2, "diamond_sword");
				tick();
			}
			report("Aegis-style silent mace (100ms swap-hit-restore steps) is flagged", triggered(), "");
			if (!triggered()) dump();
		}
		{ // MaceKill fake-fall exploit: attacker on the ground, victim takes a huge hit
			setup(); AbstractClientPlayer a = mk(2, "MaceKill");
			equip(2, "mace");
			for (int tk = 0; tk < 140; tk++) {
				a.setPos(0, 0, 2.5); face(a, 0.3 * Math.sin(tk * 0.5), 1.0, 0);
				me.health = 20f;
				if (tk % 50 == 20) { Engine.onDamage(1, 2, 2); me.health = 4f; }
				tick();
			}
			report("fake-fall mace: huge damage with no real fall is flagged", triggered() && has("no real fall"), "");
			if (!triggered()) dump();
		}
		{ // ordinary grounded mace hit (6 HP): no flag
			setup(); AbstractClientPlayer a = mk(2, "NormalMace");
			equip(2, "mace");
			for (int tk = 0; tk < 140; tk++) {
				a.setPos(0, 0, 2.5); face(a, 0.3 * Math.sin(tk * 0.5), 1.0, 0);
				me.health = 20f;
				if (tk % 50 == 20) { Engine.onDamage(1, 2, 2); me.health = 14f; }
				tick();
			}
			report("grounded mace hit doing normal 6 HP is not flagged for fake fall", !has("no real fall"), "");
		}

		// ---- new from the 120-source survey
		for (int mode = 0; mode < 2; mode++) { // smoothed (proportional) aimbot vs human-like irregular tracking
			setup(); AbstractClientPlayer a = mk(2, mode == 0 ? "SmoothAim" : "HumanTrack"); Random hr = new Random(11);
			a.setPos(0, 0, 3);
			for (int tk = 0; tk < 260; tk++) {
				double tx = 2.5 * Math.sin(tk * 0.15);
				me.setPos(tx, 0, 0);
				double want = -Math.toDegrees(Math.atan2(tx - a.getX(), 0 - a.getZ()));
				double err = PlayerTrack_wrap(want - a.headYaw);
				double k = mode == 0 ? 0.35 : 0.1 + 0.6 * hr.nextDouble();
				a.headYaw += (float) (k * err + (mode == 1 ? hr.nextGaussian() * 1.5 : 0));
				a.xRot = 0;
				if (tk % 7 == 0) Engine.onSwing(2, 0);
				tick();
			}
			report(mode == 0 ? "smooth proportional aimbot (35%/tick) is flagged" : "irregular human-like tracking is not flagged for smooth aim",
				mode == 0 ? has("proportional") : !has("proportional"), "");
		}
		{ // constant aim height at 80% of the body (not a canonical point)
			setup(); AbstractClientPlayer a = mk(2, "Const80"); Random cr = new Random(3);
			for (int tk = 0; tk < 300; tk++) { double ang = tk * 0.09; a.setPos(1.0 * Math.sin(ang), 0, 3.2 + 0.3 * Math.sin(ang * 0.7)); face(a, 0, 1.44, 0); a.headYaw += (float) (cr.nextGaussian() * 0.3); if (tk > 10 && tk % 13 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("same aim height (80%) every hit is flagged", has("same aim height") || has("exact body point"), "");
			if (!triggered()) dump();
		}
		{ // attribute swap: axe held ~100ms, mace, hit ~100ms later, while falling
			setup(); AbstractClientPlayer a = mk(2, "AttrSwap");
			equip(2, "diamond_sword");
			for (int tk = 0; tk < 120; tk++) {
				int m = tk % 40; boolean fall = m >= 18 && m < 29;
				a.setPos(0, fall ? 18 - (m - 18) * 1.4 : 0.5, 2.5); face(a, 0.3 * Math.sin(tk * 0.5), 1.0, 0);
				if (m == 22) equip(2, "netherite_axe");
				if (m == 24) equip(2, "mace");
				if (m == 26) Engine.onDamage(1, 2, 2);
				if (m == 33) equip(2, "diamond_sword");
				tick();
			}
			report("axe held then mace then hit (attribute swap) is flagged", has("attribute swap"), "");
			if (!has("attribute swap")) dump();
		}
		for (int mode = 0; mode < 2; mode++) { // robotic vs human totem re-equip timing
			setup(); AbstractClientPlayer a = mk(2, mode == 0 ? "BotTotem" : "HumTotem2"); Random tr = new Random(8);
			a.offHand = item("totem_of_undying");
			for (int tk = 0; tk < 4; tk++) tick();
			int[] human = {3, 9, 5, 12, 7};
			for (int pop = 0; pop < 5; pop++) {
				Engine.onEntityEvent(a, (byte) 35); tick();
				offhand(2, ItemStack.EMPTY);
				int gapTicks = mode == 0 ? 5 : human[pop];
				for (int i = 0; i < gapTicks; i++) tick();
				offhand(2, item("totem_of_undying"));
				for (int tk = 0; tk < 20; tk++) tick();
			}
			report(mode == 0 ? "totem re-equip with identical delay 5 times is flagged" : "varied human totem re-equip delays are not flagged",
				mode == 0 ? has("robotic") : flags() == 0, "flags=" + flags());
			if (mode == 1 && flags() > 0) dump();
		}

		// ---- mace
		{
			setup(); AbstractClientPlayer a = mk(2, "MaceNoAim");
			equip(2, "mace");
			for (int tk = 0; tk < 14; tk++) { a.setPos(0, Math.max(0.5, 7 - tk * 0.7), 2.5); a.headYaw = 0; a.xRot = 10; if (tk == 10) Engine.onDamage(1, 2, 2); tick(); }
			report("mace smash on me with crosshair off target triggers alone", triggered() && has("Mace"), "");
			if (!triggered()) dump();
		}
		{
			setup(); AbstractClientPlayer a = mk(2, "MaceAimed");
			equip(2, "mace");
			for (int tk = 0; tk < 14; tk++) { a.setPos(0, Math.max(0.5, 7 - tk * 0.7), 2.5); face(a, 0, 0.9, 0); if (tk == 10) Engine.onDamage(1, 2, 2); tick(); }
			report("aimed mace smash with mace already in hand: no flag", !triggered() && flags() == 0, "flags=" + flags());
			if (flags() > 0) dump();
		}
		{
			setup(); AbstractClientPlayer a = mk(2, "AutoMace");
			equip(2, "diamond_sword");
			for (int tk = 0; tk < 16; tk++) {
				a.setPos(0, Math.max(0.5, 8 - tk * 0.7), 2.5); face(a, 0, 0.9, 0);
				if (tk == 11) { equip(2, "mace"); sleepMs(20); Engine.onDamage(1, 2, 2); }
				tick();
			}
			report("instant swap to mace right before smash is flagged", has("swapped to mace"), "");
			if (!has("swapped to mace")) dump();
		}
		{ // same-tick order: damage packet arrives BEFORE the equipment update
			setup(); AbstractClientPlayer a = mk(2, "AutoMaceOrder");
			equip(2, "diamond_sword");
			for (int tk = 0; tk < 16; tk++) {
				a.setPos(0, Math.max(0.5, 8 - tk * 0.7), 2.5); face(a, 0, 0.9, 0);
				if (tk == 11) { Engine.onDamage(1, 2, 2); sleepMs(3); equip(2, "mace"); }
				tick();
			}
			report("swap whose equipment packet arrives just after the hit is still matched", has("swapped to mace"), "");
			if (!has("swapped to mace")) dump();
		}

		// ---- multi-target killaura
		{
			setup(); AbstractClientPlayer a = mk(2, "Aura"); AbstractClientPlayer v1 = mk(3, "V1"); AbstractClientPlayer v2 = mk(4, "V2");
			v1.teleportNoOld(-1.8, 0, 2.5); v2.teleportNoOld(1.8, 0, 2.5);
			for (int tk = 0; tk < 20; tk++) { a.setPos(0, 0, 2.5); face(a, -1.8, 0.9, 2.5); if (tk == 10) { Engine.onDamage(3, 2, 2); sleepMs(20); Engine.onDamage(4, 2, 2); } tick(); }
			report("two far-apart targets hit within 20ms triggers", triggered() && has("targets"), "");
			if (!triggered()) dump();
		}

		// ---- killaura aim-off stats
		{
			setup(); AbstractClientPlayer a = mk(2, "NoRotAura");
			for (int tk = 0; tk < 130; tk++) { a.setPos(0, 0, 2.5); a.headYaw = 90; a.xRot = 0; if (tk > 8 && tk % 12 == 0) Engine.onDamage(1, 2, 2); tick(); }
			report("hitting me while looking 90 degrees away triggers", triggered(), "flags=" + flags());
			if (!triggered()) dump();
		}
		{ // silent-rotation aura: snaps onto target for the hit then snaps back
			setup(); AbstractClientPlayer a = mk(2, "SnapAura");
			for (int tk = 0; tk < 150; tk++) {
				a.setPos(0, 0, 2.5);
				int c = tk % 12;
				if (c == 8 || c == 9) face(a, 0, 0.9, 0); else { face(a, 0, 0.9, 0); a.headYaw += 110; }
				if (c == 8 && tk > 20) Engine.onDamage(1, 2, 2);
				tick();
			}
			report("snap-to-target-and-back pattern triggers", triggered() && has("snapped"), "flags=" + flags());
			if (!triggered()) dump();
		}

		// ---- triggerbot
		{
			setup(); AbstractClientPlayer a = mk(2, "TBot");
			for (int tk = 0; tk < 170; tk++) {
				a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0);
				int c = tk % 12;
				float off = (c == 8 || c == 9) ? 6.2f : 25f;
				a.headYaw += off;
				if (c == 8 && tk > 20) Engine.onDamage(1, 2, 2);
				tick();
			}
			report("every hit lands at first crosshair contact on the edge: flagged", has("first crosshair contact"), "flags=" + flags());
			if (!has("first crosshair contact")) dump();
		}

		// ---- autototem
		{
			setup(); AbstractClientPlayer a = mk(2, "AutoTotem");
			a.offHand = item("totem_of_undying");
			for (int tk = 0; tk < 4; tk++) tick();
			for (int pop = 0; pop < 2; pop++) {
				Engine.onEntityEvent(a, (byte) 35); sleepMs(15);
				offhand(2, ItemStack.EMPTY); sleepMs(15);
				offhand(2, item("totem_of_undying"));
				for (int tk = 0; tk < 20; tk++) tick();
			}
			report("totem back ~30ms after pop, twice: triggers", triggered() && has("totem"), "");
			if (!triggered()) dump();
		}
		{
			setup(); AbstractClientPlayer a = mk(2, "HumanTotem");
			a.offHand = item("totem_of_undying");
			for (int tk = 0; tk < 4; tk++) tick();
			for (int pop = 0; pop < 3; pop++) {
				Engine.onEntityEvent(a, (byte) 35); tick();
				offhand(2, ItemStack.EMPTY);
				for (int i = 0; i < 4; i++) tick();
				offhand(2, item("totem_of_undying"));
				for (int tk = 0; tk < 20; tk++) tick();
			}
			report("human-speed totem re-equip (~250ms): no flag", flags() == 0, "flags=" + flags());
			if (flags() > 0) dump();
		}

		// ---- stun slam
		{
			setup(); AbstractClientPlayer a = mk(2, "StunSlam");
			equip(2, "netherite_axe");
			for (int tk = 0; tk < 6; tk++) { a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0); tick(); }
			Engine.onDamage(1, 2, 2); sleepMs(30); a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0); tick();
			Engine.onDamage(1, 2, 2); sleepMs(4); equip(2, "mace");
			for (int tk = 0; tk < 6; tk++) { a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0); tick(); }
			report("axe hit then mace hit ~80ms later flags 1-tick stun slam", has("axe -> mace"), "");
			if (!has("axe -> mace")) dump();
		}
		{
			setup(); AbstractClientPlayer a = mk(2, "SlowSlam");
			equip(2, "netherite_axe");
			for (int tk = 0; tk < 6; tk++) { a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0); tick(); }
			Engine.onDamage(1, 2, 2);
			for (int tk = 0; tk < 6; tk++) { a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0); tick(); }
			equip(2, "mace");
			Engine.onDamage(1, 2, 2);
			for (int tk = 0; tk < 6; tk++) { a.setPos(0, 0, 2.5); face(a, 0, 0.9, 0); tick(); }
			report("axe hit then mace hit 300ms later (human): no stun-slam flag", !has("axe -> mace"), "");
			if (has("axe -> mace")) dump();
		}

		// ---- lag guard
		{
			setup(); AbstractClientPlayer a = mk(2, "ReachDuringLag");
			for (int tk = 0; tk < 5; tk++) { a.setPos(0, 0, 4.6); face(a, 0, 0.9, 0); tick(); }
			sleepMs(400);            // client stall: queued packets all arrive at once
			Engine.onDamage(1, 2, 2); Engine.onDamage(1, 2, 2); Engine.onDamage(1, 2, 2);
			Engine.tick();
			for (int tk = 0; tk < 10; tk++) { a.setPos(0, 0, 4.6); face(a, 0, 0.9, 0); tick(); }
			report("hits processed right after a client stall are ignored", flags() == 0, "flags=" + flags());
			if (flags() > 0) dump();
		}

		// ---- anti knockback
		{
			setup(); AbstractClientPlayer v = mk(3, "AntiKB"); v.teleportNoOld(0, 0, 2);
			for (int hit = 0; hit < 8; hit++) { Engine.onDamage(3, 1, 1); for (int tk = 0; tk < 8; tk++) { v.setPos(0, 0, 2); tick(); } }
			report("victim never moves after 8 of my hits: AntiKB flagged", has("no knockback"), "");
			if (!has("no knockback")) dump();
		}
		{
			setup(); AbstractClientPlayer v = mk(3, "NormalKB"); v.teleportNoOld(0, 0, 2);
			double z = 2;
			for (int hit = 0; hit < 8; hit++) { Engine.onDamage(3, 1, 1); for (int tk = 0; tk < 8; tk++) { if (tk < 4) z += 0.15; v.setPos(0, 0, z); tick(); } }
			report("victim knocked back normally: no AntiKB flag", !has("no knockback"), "");
		}

		// ---- movement
		{
			setup(); AbstractClientPlayer p = mk(2, "Sprinter");
			for (int tk = 0; tk < 120; tk++) { p.setPos(tk * 0.28, 0, 5); tick(); }
			report("sprinting at 0.28 b/tick: no flag", flags() == 0, "flags=" + flags());
			if (flags() > 0) dump();
		}
		{
			setup(); AbstractClientPlayer p = mk(2, "SpeedHack");
			for (int tk = 0; tk < 120; tk++) { p.setPos(tk * 0.8, 0, 5); me.teleportNoOld(tk * 0.8, 0, 0); tick(); }
			report("0.8 b/tick on ground: speed flagged", has("Speed"), "");
		}
		{
			setup(); AbstractClientPlayer p = mk(2, "Blink");
			for (int tk = 0; tk < 14; tk++) { p.setPos(0, 0, 5); tick(); }
			for (int tk = 1; tk <= 4; tk++) { p.setPos(tk, 0, 5); tick(); }
			p.setPos(4, 0, 5); for (int tk = 0; tk < 3; tk++) tick();
			report("standing still then 4 blocks in 4 ticks on ground: blink flagged", has("Blink"), "");
		}
		{
			setup(); AbstractClientPlayer p = mk(2, "WindCharge");
			for (int tk = 0; tk < 14; tk++) { p.setPos(0, 0, 5); tick(); }
			p.onGround = false;
			for (int tk = 1; tk <= 4; tk++) { p.setPos(tk, 0.4 * tk, 5); tick(); }
			report("launch from standstill while airborne (wind charge/pearl): no blink flag", !has("Blink"), "");
		}
		{
			setup(); AbstractClientPlayer p = mk(2, "Flyer");
			p.onGround = false;
			for (int tk = 0; tk < 50; tk++) { p.setPos(0.1 * tk, 4, 5); tick(); }
			report("hovering 2.5s in air: fly flagged", has("Fly"), "");
		}
		{
			setup(); AbstractClientPlayer p = mk(2, "Faller");
			p.onGround = false;
			double fy = 60, fv = 0; for (int tk = 0; tk < 50; tk++) { fv = (fv + 0.08) * 0.98; fy -= fv; p.setPos(0, fy, 5); tick(); }
			report("normal falling: no fly flag", !has("Fly"), "");
		}

		// ---- notifications: a clip shows only a "Clip saved" pop-up, never the player or the cheat
		{
			setup(); CheatConfig.get().debug = false; AbstractClientPlayer a = mk(2, "ReachHack");
			for (int tk = 0; tk < 60; tk++) { a.setPos(0, 0, 4.6); face(a, 0, 0.9, 0); if (tk == 15 || tk == 30 || tk == 45) Engine.onDamage(1, 2, 2); tick(); }
			report("clip is requested, and no message names the player or a cheat (debug off)", triggered() && me.messages.stream().noneMatch(m -> m.contains("ReachHack") || m.toLowerCase().contains("cheat") || m.toLowerCase().contains("reach")), "messages=" + me.messages);
			CheatConfig.get().savedToast = true;
			net.minecraft.client.Minecraft.getInstance().toasts.count = 0;
			com.cheatclip.clip.Notifier.clipSaved();
			net.minecraft.client.gui.components.toasts.SystemToast t = (net.minecraft.client.gui.components.toasts.SystemToast) net.minecraft.client.Minecraft.getInstance().toasts.last;
			report("saved clip shows one pop-up reading 'Clip saved' and nothing else", net.minecraft.client.Minecraft.getInstance().toasts.count == 1 && t.title.getString().equals("CheatClip") && t.msg.getString().equals("Clip saved"), "");
			CheatConfig.get().savedToast = false;
			com.cheatclip.clip.Notifier.clipSaved();
			report("pop-up can be switched off", net.minecraft.client.Minecraft.getInstance().toasts.count == 1, "");
			CheatConfig.get().savedToast = true;
		}

		System.out.println("\n" + pass + " passed, " + fail + " failed");
		System.exit(fail == 0 ? 0 : 1);
	}
}
