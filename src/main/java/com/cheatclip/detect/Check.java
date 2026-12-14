package com.cheatclip.detect;

/** Every behaviour the mod can flag. Each one can be switched off individually in the menu. */
public enum Check {
	REACH("Reach", "Hits from further away than the game allows, judged with the most generous lag estimate"),
	KILLAURA("KillAura", "Hits with the crosshair off target, multi-target hits, snap-to-target-and-back rotations"),
	TRIGGERBOT("TBot / TriggerBot", "Hits land the instant the crosshair touches the hitbox, over and over"),
	AUTOTOTEM("AutoTotem", "Offhand totem re-equipped faster than a human can react"),
	AUTOMACE("AutoMace", "Mace hits with the crosshair off you, or an instant swap to mace right before a smash"),
	STUNSLAM("1-tick StunSlam", "Axe hit then mace hit within about 1-2 ticks"),
	LUNGESWAP("AutoLungeSwap", "Spear/lunge hit and instant weapon swap hit"),
	TICKSWAP("1-tick Swap", "Weapon swap and hit in the same tick, repeatedly"),
	BLINK("Blink / Teleport", "Standing still then covering several blocks in a few ticks"),
	SPEED("Speed", "Sustained horizontal speed above anything vanilla allows"),
	FLY("Fly / Hover", "Hanging in the air with no vertical movement"),
	AUTOCLICK("AutoClicker", "Swing rate no human can sustain"),
	VELOCITY("AntiKnockback", "Takes no knockback from your hits, repeatedly"),
	CRITICALS("Criticals", "Lands hits in tiny mini-hops instead of real jumps"),
	STEP("Step", "Climbs 1-block ledges in a single tick, repeatedly"),
	NOSLOW("NoSlow", "Keeps running speed while eating, drinking or drawing a bow"),
	STRAFE("Air strafe", "Changes direction in mid-air at full speed, which vanilla physics does not allow");

	public final String label;
	public final String description;

	Check(String label, String description) {
		this.label = label;
		this.description = description;
	}
}
