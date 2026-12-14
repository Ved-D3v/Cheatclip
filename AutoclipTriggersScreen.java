package com.cheatclip.gui;

import com.cheatclip.config.CheatConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** What Autoclip saves a clip for. Left column: on/off. Right column: the number that goes with it. */
public final class AutoclipTriggersScreen extends Screen {
	private final Screen parent;

	public AutoclipTriggersScreen(Screen parent) {
		super(Component.literal("Autoclip - what to clip"));
		this.parent = parent;
	}

	private static String onOff(boolean v) {
		return v ? "ON" : "OFF";
	}

	private void changed() {
		CheatConfig.save();
		rebuildWidgets();
	}

	private Button toggle(int x, int y, String label, boolean value, Runnable flip) {
		return addRenderableWidget(Button.builder(Component.literal(label + ": " + onOff(value)), b -> {
			flip.run();
			changed();
		}).bounds(x, y, 150, 20).build());
	}

	private Button number(int x, int y, String label, Runnable next) {
		return addRenderableWidget(Button.builder(Component.literal(label), b -> {
			next.run();
			changed();
		}).bounds(x, y, 150, 20).build());
	}

	@Override
	protected void init() {
		CheatConfig c = CheatConfig.get();
		int cx = width / 2;
		int l = cx - 155;
		int r = cx + 5;
		int y = 30;

		toggle(l, y, "Kill a player", c.autoKill, () -> c.autoKill = !c.autoKill);
		toggle(r, y, "Double / triple kill", c.autoMulti, () -> c.autoMulti = !c.autoMulti);

		y += 24;
		toggle(l, y, "Sword combo", c.autoCombo, () -> c.autoCombo = !c.autoCombo);
		number(r, y, "Combo: more than " + c.comboMoreThan + " hits",
			() -> c.comboMoreThan = CheatConfig.cycle(new int[] {2, 3, 4, 5, 7, 10, 15}, c.comboMoreThan));

		y += 24;
		toggle(l, y, "Crit chain", c.autoCrit, () -> c.autoCrit = !c.autoCrit);
		number(r, y, "Crits in a row: " + c.critChain,
			() -> c.critChain = CheatConfig.cycle(new int[] {2, 3, 4, 5, 6, 8}, c.critChain));

		y += 24;
		toggle(l, y, "Opponent totem pop", c.autoPop, () -> c.autoPop = !c.autoPop);
		number(r, y, "Pops needed: " + c.popsNeeded,
			() -> c.popsNeeded = CheatConfig.cycle(new int[] {1, 2, 3}, c.popsNeeded));

		y += 24;
		toggle(l, y, "Clutch kill", c.autoClutch, () -> c.autoClutch = !c.autoClutch);
		number(r, y, "Clutch: at " + (c.clutchHp / 2.0) + " hearts or less",
			() -> c.clutchHp = CheatConfig.cycle(new int[] {2, 4, 6, 8, 10}, c.clutchHp));

		y += 24;
		toggle(l, y, "Mace smash", c.autoMace, () -> c.autoMace = !c.autoMace);
		number(r, y, "Mace: fall of " + c.maceFall + "+ blocks",
			() -> c.maceFall = CheatConfig.cycle(new int[] {2, 3, 4, 6, 8, 12}, c.maceFall));

		y += 24;
		toggle(l, y, "Combos: swords only", c.comboSwordOnly, () -> c.comboSwordOnly = !c.comboSwordOnly);

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
			.bounds(cx - 100, height - 28, 200, 20).build());
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
		g.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
		g.drawCenteredString(font, Component.literal("Kills ignore the pause between clips; everything else obeys it."),
			width / 2, 30 + 24 * 7 + 4, 0x888888);
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}
}
