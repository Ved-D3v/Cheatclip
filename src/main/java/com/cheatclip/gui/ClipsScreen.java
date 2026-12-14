package com.cheatclip.gui;

import com.cheatclip.clip.ClipManager;
import com.cheatclip.clip.Recorder;
import com.cheatclip.config.CheatConfig;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/**
 * Main menu, laid out like Flashback's: recording settings on top, saved clips below.
 */
public final class ClipsScreen extends Screen {
	private static final String[] SENS = {"Low", "Medium", "High"};
	private static final int ROW_H = 24;

	private final Screen parent;
	private List<ClipManager.ClipFile> clips;
	private int page;
	private int listTop;
	private int rowsPerPage;

	public ClipsScreen(Screen parent) {
		super(Component.literal("CheatClip"));
		this.parent = parent;
		this.clips = ClipManager.list();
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

		// Recording settings are general: they apply to CheatClip clips, Autoclip clips and manual clips alike.
		addRenderableWidget(Button.builder(Component.literal("Quality preset: " + c.presetName()), b -> {
			c.nextPreset();
			changed();
		}).bounds(cx - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Resolution: " + c.height + "p"), b -> {
			c.height = CheatConfig.cycle(CheatConfig.HEIGHTS, c.height);
			changed();
		}).bounds(cx + 5, y, 150, 20).build());

		y += 24;
		addRenderableWidget(Button.builder(Component.literal("FPS: " + c.fps), b -> {
			c.fps = CheatConfig.cycle(CheatConfig.FPS_VALUES, c.fps);
			changed();
		}).bounds(cx - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Video quality: " + c.jpegQuality + "%"), b -> {
			c.jpegQuality = CheatConfig.cycle(CheatConfig.QUALITIES, c.jpegQuality);
			changed();
		}).bounds(cx + 5, y, 150, 20).build());

		y += 24;
		addRenderableWidget(Button.builder(Component.literal("Clip length: " + c.clipSeconds + "s"), b -> {
			c.clipSeconds = CheatConfig.cycle(CheatConfig.LENGTHS, c.clipSeconds);
			changed();
		}).bounds(cx - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Sensitivity: " + SENS[c.sensitivity]), b -> {
			c.sensitivity = (c.sensitivity + 1) % 3;
			changed();
		}).bounds(cx + 5, y, 150, 20).build());

		y += 24;
		addRenderableWidget(Button.builder(Component.literal("Detection: " + (c.cheatclipEnabled ? "ON" : "OFF") + "  (checks...)"), b ->
			minecraft.setScreen(new ChecksScreen(this))).bounds(cx - 155, y, 150, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Autoclip: " + (c.autoclipEnabled ? "ON" : "OFF") + "  (open...)"), b ->
			minecraft.setScreen(new AutoclipScreen(this))).bounds(cx + 5, y, 150, 20).build());

		// ---- clip list ----
		listTop = y + 24 + 34;
		rowsPerPage = Math.max(1, (height - listTop - 36) / ROW_H);
		int pages = Math.max(1, (clips.size() + rowsPerPage - 1) / rowsPerPage);
		page = Math.max(0, Math.min(page, pages - 1));

		int from = page * rowsPerPage;
		int to = Math.min(clips.size(), from + rowsPerPage);
		for (int i = from; i < to; i++) {
			ClipManager.ClipFile cf = clips.get(i);
			int ry = listTop + (i - from) * ROW_H;
			addRenderableWidget(Button.builder(Component.literal("Play"), b ->
				minecraft.setScreen(new ClipViewerScreen(this, cf))).bounds(cx + 40, ry, 55, 20).build());
			addRenderableWidget(Button.builder(Component.literal("Delete"), b -> {
				ClipManager.delete(cf);
				clips = ClipManager.list();
				rebuildWidgets();
			}).bounds(cx + 100, ry, 55, 20).build());
		}

		int by = height - 28;
		Button prev = Button.builder(Component.literal("< Prev"), b -> {
			page--;
			rebuildWidgets();
		}).bounds(cx - 160, by, 70, 20).build();
		prev.active = page > 0;
		addRenderableWidget(prev);
		addRenderableWidget(Button.builder(Component.literal("Open folder"), b ->
			Util.getPlatform().openFile(ClipManager.dir().toFile())).bounds(cx - 85, by, 80, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose())
			.bounds(cx, by, 80, 20).build());
		Button next = Button.builder(Component.literal("Next >"), b -> {
			page++;
			rebuildWidgets();
		}).bounds(cx + 85, by, 70, 20).build();
		next.active = page < pages - 1;
		addRenderableWidget(next);
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
		CheatConfig c = CheatConfig.get();
		int cx = width / 2;
		g.drawCenteredString(font, title, cx, 10, 0xFFFFFF);
		g.drawCenteredString(font, Component.literal(com.cheatclip.detect.Engine.hookStatus()), cx, 20, 0x777777);

		// status line under the settings
		int infoY = 30 + 24 * 4;
		String status = String.format("Buffer: %.0fs / %.0f MB   (about %d MB RAM at these settings)",
			Recorder.bufferedSeconds(), Recorder.bufferedMb(), c.estimatedRamMb());
		g.drawCenteredString(font, Component.literal(status), cx, infoY, 0xAAAAAA);
		if (c.heavy()) {
			g.drawCenteredString(font, Component.literal("High resolution / FPS can reduce game FPS on weak PCs."), cx, infoY + 11, 0xFF9955);
		}

		// clip list panel
		int pages = Math.max(1, (clips.size() + rowsPerPage - 1) / rowsPerPage);
		g.drawString(font, Component.literal("Saved clips (" + clips.size() + ")   page " + (page + 1) + "/" + pages),
			cx - 155, listTop - 14, 0xFFFFFF);
		g.fill(cx - 160, listTop - 3, cx + 160, listTop + rowsPerPage * ROW_H - 1, 0x66000000);
		if (clips.isEmpty()) {
			g.drawCenteredString(font, Component.literal("No clips yet. They appear here automatically (CheatClip, Autoclip or the manual key)."),
				cx, listTop + 6, 0x888888);
		}

		int from = page * rowsPerPage;
		int to = Math.min(clips.size(), from + rowsPerPage);
		SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm");
		for (int i = from; i < to; i++) {
			ClipManager.ClipFile cf = clips.get(i);
			int ry = listTop + (i - from) * ROW_H;
			String label = fmt.format(new Date(cf.meta().timeMs)) + "  " + cf.meta().player;
			String sub = cf.meta().summary == null || cf.meta().summary.isEmpty() ? "Manual clip" : cf.meta().summary;
			g.drawString(font, font.plainSubstrByWidth(label, 195), cx - 155, ry + 1, 0xFFFFFF);
			g.drawString(font, font.plainSubstrByWidth(sub, 195), cx - 155, ry + 12, 0xAAAAAA);
		}
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}
}
