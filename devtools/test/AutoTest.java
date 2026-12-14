import com.cheatclip.config.CheatConfig;
import com.cheatclip.detect.Autoclip;
import com.cheatclip.detect.Engine;
import net.minecraft.client.player.AbstractClientPlayer;

/** Autoclip triggers, the per-feature switches and the manual-clip gate. Run after SimTest's helpers are available. */
public class AutoTest extends SimTest {
	static int p, f;

	static void check(String name, boolean ok, String extra) {
		System.out.println((ok ? "PASS " : "FAIL ") + name + "  " + extra);
		if (ok) p++; else f++;
	}

	static AbstractClientPlayer fresh() {
		setup();
		CheatConfig c = CheatConfig.get();
		c.cheatclipEnabled = false; c.autoclipEnabled = true;
		c.autoKill = c.autoCombo = c.autoCrit = c.autoPop = c.autoClutch = c.autoMace = c.autoMulti = true;
		c.comboMoreThan = 5; c.comboSwordOnly = true; c.critChain = 3; c.popsNeeded = 1; c.clutchHp = 6; c.maceFall = 4;
		c.autoCooldownSeconds = 10; c.postRollSeconds = 2;
		me.mainHand = item("diamond_sword");
		AbstractClientPlayer v = mk(2, "Victim");
		v.setPos(0, 0, 2.5);
		return v;
	}

	static void hit(int victim) { Engine.onDamage(victim, 1, 1); }
	static void ticks(int n) throws Exception { for (int i = 0; i < n; i++) tick(); }
	static String kinds() { return String.join(",", Autoclip.KINDS); }

	static void kill(AbstractClientPlayer v) { v.health = 0; Engine.onEntityEvent(v, (byte) 3); }

	static void combo(int hits, int gapTicks) throws Exception {
		for (int i = 0; i < hits; i++) { hit(2); ticks(gapTicks); }
	}

	public static void main(String[] a) throws Exception {
		com.cheatclip.detect.Clock.use(() -> fakeNs);
		AbstractClientPlayer v;

		v = fresh(); hit(2); ticks(2); kill(v);
		check("kill: clip on killing a player", Autoclip.CLIPS == 1 && kinds().equals("kill"), kinds());

		v = fresh(); hit(2); ticks(2); v.health = 0; ticks(2);
		check("kill: caught by health polling when the death event is missed", Autoclip.CLIPS == 1 && kinds().equals("kill"), kinds());

		v = fresh(); CheatConfig.get().autoKill = false; CheatConfig.get().autoClutch = false; hit(2); ticks(2); kill(v);
		check("kill: switch off -> no clip", Autoclip.CLIPS == 0, kinds());

		v = fresh(); kill(v);
		check("kill: a player I never hit dying gives no clip", Autoclip.CLIPS == 0, kinds());

		v = fresh(); combo(6, 8); ticks(40);
		check("combo: 6 sword hits (more than 5) -> clip", Autoclip.CLIPS == 1 && kinds().equals("combo"), kinds());

		v = fresh(); combo(5, 8); ticks(40);
		check("combo: exactly 5 hits -> no clip", Autoclip.CLIPS == 0, kinds());

		v = fresh(); CheatConfig.get().comboMoreThan = 3; combo(4, 8); ticks(40);
		check("combo: threshold is configurable (more than 3)", Autoclip.CLIPS == 1, kinds());

		v = fresh(); combo(4, 8); me.health -= 4; ticks(2); combo(3, 8); ticks(40);
		check("combo: broken when the opponent hits back (4 + 3, no clip)", Autoclip.CLIPS == 0, kinds());

		v = fresh(); combo(7, 8); me.health -= 4; ticks(2);
		check("combo: 7 hits then hit back -> clip right away", Autoclip.CLIPS == 1, kinds());

		v = fresh(); me.mainHand = item("diamond_axe"); combo(8, 8); ticks(40);
		check("combo: axe does not count while swords-only is on", Autoclip.CLIPS == 0, kinds());

		v = fresh(); me.mainHand = item("diamond_axe"); CheatConfig.get().comboSwordOnly = false; combo(8, 8); ticks(40);
		check("combo: axe counts when swords-only is off", Autoclip.CLIPS == 1, kinds());

		v = fresh(); combo(5, 8); kill(v); ticks(40);
		check("combo: a 5-hit combo ending in a kill is just the kill clip", Autoclip.CLIPS == 1 && kinds().equals("kill"), kinds());

		v = fresh(); combo(8, 8); kill(v); ticks(40);
		check("combo: 8-hit combo + kill is one clip, not two", Autoclip.CLIPS == 1 && kinds().equals("kill"), kinds());

		// crits: falling in the air, not sprinting
		v = fresh(); me.onGround = false; me.fallDistance = 1.5;
		ticks(4); for (int i = 0; i < 3; i++) { hit(2); ticks(14); } ticks(60);
		check("crit chain: 3 crits in a row -> clip", Autoclip.CLIPS == 1 && kinds().equals("crit"), kinds());

		v = fresh(); me.onGround = false; me.fallDistance = 1.5;
		ticks(4); for (int i = 0; i < 2; i++) { hit(2); ticks(14); } ticks(60);
		check("crit chain: only 2 crits -> no clip", Autoclip.CLIPS == 0, kinds());

		v = fresh(); me.onGround = false; me.fallDistance = 1.5; me.sprinting = true;
		ticks(4); for (int i = 0; i < 4; i++) { hit(2); ticks(14); } ticks(60);
		check("crit chain: sprint hits are not crits", Autoclip.CLIPS == 0, kinds());

		v = fresh(); me.onGround = true; me.fallDistance = 0;
		ticks(4); for (int i = 0; i < 4; i++) { hit(2); ticks(14); } ticks(60);
		check("crit chain: standing hits are not crits", Autoclip.CLIPS == 0, kinds());

		v = fresh(); me.onGround = false; me.fallDistance = 1.5;
		ticks(4); hit(2); ticks(14); hit(2); ticks(14); me.onGround = true; me.fallDistance = 0; ticks(3); hit(2); ticks(80);
		check("crit chain: a normal hit in the middle breaks the chain", Autoclip.CLIPS == 0, kinds());

		v = fresh(); hit(2); ticks(2); Engine.onEntityEvent(v, (byte) 35);
		check("totem pop: opponent pops after I hit them -> clip", Autoclip.CLIPS == 1 && kinds().equals("pop"), kinds());

		v = fresh(); Engine.onEntityEvent(v, (byte) 35);
		check("totem pop: a stranger's pop gives no clip", Autoclip.CLIPS == 0, kinds());

		v = fresh(); CheatConfig.get().popsNeeded = 2; hit(2); ticks(2); Engine.onEntityEvent(v, (byte) 35);
		boolean one = Autoclip.CLIPS == 0; ticks(10); Engine.onEntityEvent(v, (byte) 35);
		check("totem pop: needs 2 pops when configured", one && Autoclip.CLIPS == 1, kinds());

		v = fresh(); me.health = 4f; hit(2); ticks(2); kill(v);
		check("clutch: kill at 2 hearts -> clutch clip", Autoclip.CLIPS == 1 && kinds().equals("clutch"), kinds());

		v = fresh(); me.health = 4f; CheatConfig.get().autoClutch = false; hit(2); ticks(2); kill(v);
		check("clutch: switched off -> plain kill clip", Autoclip.CLIPS == 1 && kinds().equals("kill"), kinds());

		v = fresh(); AbstractClientPlayer v2 = mk(3, "Second"); v2.setPos(1, 0, 2.5);
		hit(2); ticks(2); kill(v); ticks(80); hit(3); ticks(2); kill(v2);
		check("multi kill: second kill within 30s -> double kill clip", Autoclip.CLIPS == 2 && kinds().equals("kill,multi"), kinds());

		v = fresh(); v2 = mk(3, "Second"); v2.setPos(1, 0, 2.5);
		hit(2); ticks(1); kill(v); ticks(2); hit(3); ticks(1); kill(v2);
		check("multi kill: two kills inside 3s are one clip (the first one's footage covers both)", Autoclip.CLIPS == 1, kinds());

		v = fresh(); me.mainHand = item("mace"); me.onGround = false; me.fallDistance = 7; ticks(3); hit(2);
		check("mace smash after a 7 block fall -> clip", Autoclip.CLIPS == 1 && kinds().equals("mace"), kinds());

		v = fresh(); me.mainHand = item("mace"); me.onGround = false; me.fallDistance = 2; ticks(3); hit(2);
		check("mace: short fall -> no clip", Autoclip.CLIPS == 0, kinds());

		v = fresh(); hit(2); ticks(2); Engine.onEntityEvent(v, (byte) 35); ticks(100); Engine.onEntityEvent(v, (byte) 35);
		check("cooldown: second pop 5s later is held back", Autoclip.CLIPS == 1, kinds());
		ticks(200); Engine.onEntityEvent(v, (byte) 35); hit(2); ticks(2); Engine.onEntityEvent(v, (byte) 35);
		check("cooldown: after the pause another clip is allowed", Autoclip.CLIPS == 2, kinds());

		v = fresh(); CheatConfig.get().autoclipEnabled = false; hit(2); ticks(2); kill(v);
		check("Autoclip switch off -> nothing", Autoclip.CLIPS == 0, kinds());

		// Autoclip works with the detector off, and the detector works with Autoclip off
		v = fresh();
		for (int tk = 0; tk < 60; tk++) { v.setPos(0, 0, 4.6); face(v, 0, 0.9, 0); if (tk == 15 || tk == 30 || tk == 45) Engine.onDamage(1, 2, 2); tick(); }
		check("detector off: a reach hacker is not clipped", Engine.CLIPS == 0, "");

		setup(); CheatConfig c = CheatConfig.get(); c.cheatclipEnabled = true; c.autoclipEnabled = false;
		v = mk(2, "ReachHack");
		for (int tk = 0; tk < 60; tk++) { v.setPos(0, 0, 4.6); face(v, 0, 0.9, 0); if (tk == 15 || tk == 30 || tk == 45) Engine.onDamage(1, 2, 2); tick(); }
		check("detector on, Autoclip off: reach hacker clipped, no Autoclip clips", Engine.CLIPS > 0 && Autoclip.CLIPS == 0, "");

		c = CheatConfig.get();
		c.cheatclipEnabled = false; c.autoclipEnabled = false; c.manualClipEnabled = false;
		boolean off = !c.recordingNeeded();
		c.manualClipEnabled = true;
		check("recorder runs only while some feature is on", off && c.recordingNeeded(), "");
		c.manualClipEnabled = false; c.autoclipEnabled = true;
		check("Autoclip alone keeps the recorder running", c.recordingNeeded(), "");

		System.out.println(p + " passed, " + f + " failed");
		System.exit(f == 0 ? 0 : 1);
	}
}
