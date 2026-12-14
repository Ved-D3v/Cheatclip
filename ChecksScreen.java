package com.cheatclip.gui;

import com.cheatclip.config.CheatConfig;
import com.cheatclip.detect.Check;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Per-check on/off switches plus alert options. */
public final class ChecksScreen extends Screen {
	private final Screen parent;

	public ChecksScreen(Screen parent) {
		super(Component.literal("CheatClip - Detection checks"));
		this.parent = parent;
	}

	private static String onOff(boolean v) {
		return v ? "ON" : "OFF";
	}

	@Override
	protected void init() {
		CheatConfig c = CheatConfig.get();
		int cx = width / 2;
		int y = 30;
		addRenderableWidget(Button.builder(Component.literal("CheatClip detection (clip suspected cheaters): " + onOff(c.cheatclipEnabled)), b -> {
			c.cheatclipEnabled = !c.cheatclipEnabled;
			CheatConfig.save();
			rebuildWidgets();
		}).bounds(cx - 155, y, 310, 20).build());
		y += 28;
		addRenderableWidget(Button.builder(Component.literal("Sensitivity: " + new String[] {"Low", "Medium", "High"}[c.sensitivity]), b -> {
			c.sensitivity = (c.sensitivity + 1) % 3;
			CheatConfig.save();
			rebuildWidgets();
		}).bounds(cx - 155, y, 310, 20).build());
		y += 28;
		Check[] all = Check.values();
		for (int i = 0; i < all.length; i++) {
			Check ch = all[i];
			int x = (i % 2 == 0) ? cx - 155 : cx + 5;
			addRenderableWidget(Button.builder(Component.literal(ch.label + ": " + onOff(c.isEnabled(ch))), b -> {
				c.setEnabled(ch, !c.isEnabled(ch));
				CheatConfig.save();
				rebuildWidgets();
			}).bounds(x, y, 150, 20).build());
			if (i % 2 == 1) {
				y += 24;
			}
		}
		if (all.length % 2 == 1) {
			y += 24;
		}
		y += 8;

		addRenderableWidget(Button.builder(Component.literal("Only fights involving me: " + onOff(c.involvedOnly)), b -> {
			c.involvedOnly = !c.involvedOnly;
			CheatConfig.save();
			rebuildWidgets();
		}).bounds(cx - 155, y, 310, 20).build());
		y += 24;
		addRenderableWidget(Button.builder(Component.literal("Debug: log every raw flag to latest.log: " + onOff(c.debug)), b -> {
			c.debug = !c.debug;
			CheatConfig.save();
			rebuildWidgets();
		}).bounds(cx - 155, y, 310, 20).build());
		y += 24;
		addRenderableWidget(Button.builder(Component.literal("\"Clip saved\" pop-up: " + onOff(c.savedToast)), b -> {
			c.savedToast = !c.savedToast;
			CheatConfig.save();
			rebuildWidgets();
		}).bounds(cx - 155, y, 310, 20).build());

		y += 24;
		addRenderableWidget(Button.builder(Component.literal("Confirm with ping + TPS before clipping: " + onOff(c.confirmWithPingTps)), b -> {
			c.confirmWithPingTps = !c.confirmWithPingTps;
			CheatConfig.save();
			rebuildWidgets();
		}).bounds(cx - 155, y, 310, 20).build());

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
			.bounds(cx - 100, height - 28, 200, 20).build());
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
		g.drawCenteredString(font, title, width / 2, 10, 0xFFFFFF);
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}
}
