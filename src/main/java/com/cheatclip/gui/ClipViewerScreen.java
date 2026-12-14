package com.cheatclip.gui;

import com.cheatclip.clip.ClipManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.text.SimpleDateFormat;
import java.util.Date;

/** Plays one saved clip. */
public final class ClipViewerScreen extends Screen {
	private final Screen parent;
	private final ClipManager.ClipFile clip;
	private ClipPlayer player;
	private boolean started;
	private boolean loading = true;
	private boolean failed;
	private Button playButton;

	private int barX;
	private int barY;
	private int barW;

	public ClipViewerScreen(Screen parent, ClipManager.ClipFile clip) {
		super(Component.literal("Clip"));
		this.parent = parent;
		this.clip = clip;
	}

	@Override
	protected void init() {
		if (!started) {
			started = true;
			ClipPlayer.open(clip.avi(), p -> {
				loading = false;
				if (p == null) {
					failed = true;
				} else if (Minecraft.getInstance().screen == this) {
					player = p;
				} else {
					p.close(); // screen was closed while loading
				}
			});
		}
		int cx = width / 2;
		int y = height - 28;
		String src = clip.meta().source;
		if (src == null || src.isEmpty() || src.equals("cheatclip")) { // only cheat clips can be rated as false flags
			addRenderableWidget(Button.builder(Component.literal(verdictLabel(true)), b -> vote(true))
				.bounds(cx - 155, y - 24, 150, 20).build());
			addRenderableWidget(Button.builder(Component.literal(verdictLabel(false)), b -> vote(false))
				.bounds(cx + 5, y - 24, 150, 20).build());
		}
		playButton = addRenderableWidget(Button.builder(Component.literal("Pause"), b -> {
			if (player != null) {
				player.togglePlay();
			}
		}).bounds(cx - 155, y, 100, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Restart"), b -> {
			if (player != null) {
				player.restart();
			}
		}).bounds(cx - 50, y, 100, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose())
			.bounds(cx + 55, y, 100, 20).build());
	}

	private String verdictLabel(boolean falseFlag) {
		String v = clip.meta().verdict == null ? "" : clip.meta().verdict;
		if (falseFlag) {
			return (v.equals("false") ? "[x] " : "") + "False flag (legit player)";
		}
		return (v.equals("correct") ? "[x] " : "") + "Correct (cheater)";
	}

	/** Teach the detector: false flag makes the flagged checks stricter, correct makes them slightly looser. */
	private void vote(boolean falseFlag) {
		var m = clip.meta();
		String want = falseFlag ? "false" : "correct";
		if (want.equals(m.verdict)) {
			return;
		}
		m.verdict = want;
		if (m.checks != null) {
			for (String label : m.checks) {
				com.cheatclip.config.CheatConfig.get().learn(label, falseFlag);
			}
		}
		com.cheatclip.config.CheatConfig.save();
		ClipManager.saveMeta(clip);
		rebuildWidgets();
	}

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
		if (player != null) {
			player.update();
			playButton.setMessage(Component.literal(player.playing() ? "Pause" : "Play"));
		}

		int cx = width / 2;
		g.drawCenteredString(font, title, cx, 8, 0xFFFFFF);
		String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(clip.meta().timeMs));
		g.drawCenteredString(font, Component.literal(clip.meta().player + "  -  " + when), cx, 20, 0xFFCC66);
		String sub = clip.meta().summary == null || clip.meta().summary.isEmpty() ? "manual clip" : clip.meta().summary;
		g.drawCenteredString(font, Component.literal(sub + "   (ping " + clip.meta().targetPingMs
			+ "ms, you " + clip.meta().yourPingMs + "ms, TPS " + clip.meta().tps + ")"), cx, 32, 0xAAAAAA);

		int lineY = 44;
		if (clip.meta().details != null) {
			for (int i = 0; i < Math.min(2, clip.meta().details.size()); i++) {
				g.drawCenteredString(font, Component.literal(font.plainSubstrByWidth(clip.meta().details.get(i), width - 20)),
					cx, lineY, 0x888888);
				lineY += 11;
			}
		}

		int top = lineY + 4;
		int availH = height - top - 76;
		int availW = width - 40;
		if (player != null) {
			double aspect = player.width() / (double) player.height();
			int dw = availW;
			int dh = (int) (dw / aspect);
			if (dh > availH) {
				dh = availH;
				dw = (int) (dh * aspect);
			}
			int x = cx - dw / 2;
			g.fill(x - 2, top - 2, x + dw + 2, top + dh + 2, 0xFF000000);
			if (player.hasFrame()) {
				g.blit(RenderPipelines.GUI_TEXTURED, player.texture(), x, top, 0f, 0f, dw, dh, player.width(), player.height(), player.width(), player.height());
			}

			barX = x;
			barW = dw;
			barY = top + dh + 8;
			g.fill(barX, barY, barX + barW, barY + 6, 0xFF333333);
			g.fill(barX, barY, barX + (int) (barW * player.progress()), barY + 6, 0xFF55CC55);
			g.drawString(font, String.format("%.1f / %.1fs", player.positionSeconds(), player.durationSeconds()),
				barX, barY + 10, 0xAAAAAA);
		} else {
			String msg = failed ? "Could not open this clip." : "Loading...";
			g.drawCenteredString(font, Component.literal(msg), cx, height / 2, failed ? 0xFF5555 : 0xFFFFFF);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();
		if (player != null && event.button() == 0 && mouseX >= barX && mouseX <= barX + barW
			&& mouseY >= barY - 3 && mouseY <= barY + 9) {
			player.seek((mouseX - barX) / barW);
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void removed() {
		if (player != null) {
			player.close();
			player = null;
		}
		loading = false;
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}
}
