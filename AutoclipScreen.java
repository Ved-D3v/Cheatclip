package com.cheatclip.gui;

import com.cheatclip.CheatClipMod;
import com.cheatclip.config.CheatConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Autoclip: the same recording settings as CheatClip (they are shared), the Autoclip and manual-clip switches,
 * and a way into the trigger settings.
 */
public final class AutoclipScreen extends Screen {
	private final Screen parent;
	private int infoY;

	public AutoclipScreen(Screen parent) {
		super(Component.literal("Autoclip"));
		this.parent = parent;
	}

	private static String onOff(boolean v) {
		return v ? "ON" : "OFF";
	}

	private void changed() {
		CheatConfig.save();
		rebuildWidgets();
	}

	@Override
	protected void init() {
		CheatConfig c = CheatConfig.get();
		int cx = width / 2;
		int y = 30;

		addRenderableWidget(Button.builder(Component.literal("Autoclip: " + onOff(c.autoclipEnabled)), b -> {
			c.autoclipEnabled = !c.autoclipEnabled;
			changed();
		}).bounds(cx - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Manual clip key: " + onOff(c.manualClipEnabled)), b -> {
			c.manualClipEnabled = !c.manualClipEnabled;
			changed();
		}).bounds(cx + 5, y, 150, 20).build());

		// Same settings as the CheatClip menu: changing them here changes them there.
		y += 28;
		y = RecordingSettings.build(cx, y, w -> addRenderableWidget(w), this::changed);
		addRenderableWidget(Button.builder(Component.literal("Pause between clips: " + c.autoCooldownSeconds + "s"), b -> {
			c.autoCooldownSeconds = CheatConfig.cycle(new int[] {0, 5, 10, 20, 30, 60}, c.autoCooldownSeconds);
			changed();
		}).bounds(cx - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("What to clip..."), b ->
			minecraft.setScreen(new AutoclipTriggersScreen(this))).bounds(cx + 5, y, 150, 20).build());

		y += 28;
		addRenderableWidget(Button.builder(Component.literal("Clip the last " + c.clipSeconds + "s now"), b -> {
			CheatClipMod.manualClip(minecraft);
			onClose();
		}).bounds(cx - 155, y, 310, 20).build());

		infoY = y + 28;
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
			.bounds(cx - 100, height - 28, 200, 20).build());
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
		CheatConfig c = CheatConfig.get();
		int cx = width / 2;
		g.drawCenteredString(font, title, cx, 10, 0xFFFFFF);
		int y = infoY;
		g.drawCenteredString(font, Component.literal("Manual clip key: " + CheatClipMod.manualKeyName()
			+ "   (change it in Options > Controls > Key Binds > CheatClip)"), cx, y, 0xAAAAAA);
		g.drawCenteredString(font, Component.literal("Quality, FPS and length are shared with the CheatClip menu."), cx, y + 12, 0x777777);
		if (!c.replayMode() && c.heavy()) {
			g.drawCenteredString(font, Component.literal("High resolution / FPS can reduce game FPS on weak PCs."), cx, y + 24, 0xFF9955);
		}
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}
}
