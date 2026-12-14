package com.cheatclip.gui;

import com.cheatclip.clip.ClipManager;
import com.cheatclip.config.CheatConfig;
import com.cheatclip.replay.ReplayData;
import com.cheatclip.replay.ReplayView;
import com.cheatclip.replay.Raster;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Plays a replay clip with a free camera. The scene is drawn by a software renderer on a background thread, so the
 * game never waits for it: the main thread only uploads the newest finished picture.
 * <p>
 * Keys: W A S D move, E / Q up / down, Shift fast, Space play/pause, Left/Right seek 5 s, mouse drag looks,
 * wheel zooms in follow mode, Tab next player, V view mode.
 */
public final class ReplayViewerScreen extends Screen {
	private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("cheatclip", "replay_view");
	private static final double[] SPEEDS = {0.25, 0.5, 1.0, 2.0, 4.0};

	private record Request(ReplayView.Pose pose) {}

	private record Done(int[] pixels, ReplayView.Overlay overlay) {}

	private final Screen parent;
	private final ClipManager.ClipFile clip;

	private ReplayView view;
	private boolean started, loading = true, failed;
	private int imgW, imgH;
	private DynamicTexture texture;
	private boolean hasPicture;
	private ReplayView.Overlay overlay = new ReplayView.Overlay();

	private final AtomicReference<Request> request = new AtomicReference<>();
	private final AtomicReference<Done> done = new AtomicReference<>();
	private volatile boolean closed;
	private long lastSubmitNs, lastUpdateNs = System.nanoTime();
	private final Set<Integer> down = new HashSet<>();

	private Button playBtn, speedBtn, viewBtn, targetBtn, raysBtn;
	private int barX, barY, barW, picX, picY, picW, picH;

	public ReplayViewerScreen(Screen parent, ClipManager.ClipFile clip) {
		super(Component.literal("Replay"));
		this.parent = parent;
		this.clip = clip;
	}

	@Override
	protected void init() {
		if (!started) {
			started = true;
			Thread t = new Thread(() -> {
				try (InputStream in = new BufferedInputStream(Files.newInputStream(clip.avi()))) {
					ReplayData.Clip data = ReplayData.read(in);
					ReplayView v = new ReplayView(data);
					Minecraft.getInstance().execute(() -> opened(v));
				} catch (Throwable e) {
					com.cheatclip.Log.info("Could not open replay: " + e);
					Minecraft.getInstance().execute(() -> {
						loading = false;
						failed = true;
					});
				}
			}, "CheatClip-ReplayLoader");
			t.setDaemon(true);
			t.start();
		}
		int cx = width / 2;
		int y1 = height - 50, y2 = height - 26;
		playBtn = addRenderableWidget(Button.builder(Component.literal("Pause"), b -> {
			if (view != null) {
				if (!view.playing && view.tick >= view.frameCount() - 1) {
					view.tick = 0;
				}
				view.playing = !view.playing;
			}
		}).bounds(cx - 168, y1, 80, 20).build());
		addRenderableWidget(Button.builder(Component.literal("-5s"), b -> {
			if (view != null) view.seekSeconds(-5);
		}).bounds(cx - 84, y1, 50, 20).build());
		addRenderableWidget(Button.builder(Component.literal("+5s"), b -> {
			if (view != null) view.seekSeconds(5);
		}).bounds(cx - 30, y1, 50, 20).build());
		speedBtn = addRenderableWidget(Button.builder(Component.literal("Speed 1x"), b -> {
			if (view != null) {
				int i = 0;
				for (int k = 0; k < SPEEDS.length; k++) {
					if (SPEEDS[k] == view.speed) i = k;
				}
				view.speed = SPEEDS[(i + 1) % SPEEDS.length];
			}
		}).bounds(cx + 24, y1, 70, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(cx + 98, y1, 70, 20).build());

		viewBtn = addRenderableWidget(Button.builder(Component.literal("View: POV"), b -> {
			if (view != null) view.cycleMode();
		}).bounds(cx - 168, y2, 100, 20).build());
		addRenderableWidget(Button.builder(Component.literal("<"), b -> {
			if (view != null) view.cycleTarget(-1);
		}).bounds(cx - 64, y2, 20, 20).build());
		targetBtn = addRenderableWidget(Button.builder(Component.literal("Player"), b -> {
			if (view != null) view.cycleTarget(1);
		}).bounds(cx - 40, y2, 110, 20).build());
		raysBtn = addRenderableWidget(Button.builder(Component.literal("Aim rays"), b -> {
			CheatConfig c = CheatConfig.get();
			c.replayRays = !c.replayRays;
			CheatConfig.save();
		}).bounds(cx + 74, y2, 94, 20).build());
	}

	private void opened(ReplayView v) {
		loading = false;
		if (minecraft.screen != this) {
			return;
		}
		CheatConfig c = CheatConfig.get();
		view = v;
		view.renderDistance = c.replayDistance;
		imgH = Math.max(90, c.replayHeight);
		imgW = imgH * 16 / 9;
		texture = new DynamicTexture(() -> "cheatclip_replay", new NativeImage(imgW, imgH, false));
		minecraft.getTextureManager().register(TEXTURE, texture);
		Thread t = new Thread(this::renderLoop, "CheatClip-ReplayRender");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY + 1);
		t.start();
	}

	// ------------------------------------------------------------------ render thread

	private void renderLoop() {
		Raster r = new Raster(imgW, imgH);
		Request last = null;
		while (!closed) {
			Request req = request.get();
			if (req == null || req == last) {
				try {
					Thread.sleep(3);
				} catch (InterruptedException e) {
					return;
				}
				continue;
			}
			last = req;
			try {
				ReplayView.Overlay ov = view.draw(r, req.pose());
				done.set(new Done(r.pix.clone(), ov));
			} catch (Throwable t) {
				com.cheatclip.Log.info("Replay render error: " + t);
				try {
					Thread.sleep(200);
				} catch (InterruptedException e) {
					return;
				}
			}
		}
	}

	// ------------------------------------------------------------------ main thread

	@Override
	public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
		super.renderBackground(g, mouseX, mouseY, partialTick);
		int cx = width / 2;
		g.drawCenteredString(font, Component.literal("Replay  -  " + clip.meta().player), cx, 6, 0xFFCC66);
		String sub = clip.meta().summary == null || clip.meta().summary.isEmpty() ? "Manual clip" : clip.meta().summary;
		g.drawCenteredString(font, Component.literal(font.plainSubstrByWidth(sub, width - 20)), cx, 17, 0xAAAAAA);

		if (view == null) {
			String msg = failed ? "Could not open this replay." : "Loading...";
			g.drawCenteredString(font, Component.literal(msg), cx, height / 2, failed ? 0xFF5555 : 0xFFFFFF);
			return;
		}

		// time, input, camera
		long now = System.nanoTime();
		double dt = Math.min(0.1, (now - lastUpdateNs) / 1e9);
		lastUpdateNs = now;
		double fwd = (down.contains(GLFW.GLFW_KEY_W) ? 1 : 0) - (down.contains(GLFW.GLFW_KEY_S) ? 1 : 0);
		double side = (down.contains(GLFW.GLFW_KEY_A) ? 1 : 0) - (down.contains(GLFW.GLFW_KEY_D) ? 1 : 0);
		double up = (down.contains(GLFW.GLFW_KEY_E) ? 1 : 0) - (down.contains(GLFW.GLFW_KEY_Q) ? 1 : 0);
		if ((fwd != 0 || side != 0 || up != 0) && view.mode != ReplayView.Mode.FREE) {
			view.goTo(ReplayView.Mode.FREE, view.targetId);
		}
		view.rays = CheatConfig.get().replayRays;
		view.update(dt, fwd, side, up, down.contains(GLFW.GLFW_KEY_LEFT_SHIFT));

		int fpsCap = Math.max(5, CheatConfig.get().replayFps);
		if (now - lastSubmitNs >= 1_000_000_000L / fpsCap) {
			ReplayView.Pose p = view.pose();
			if (p != null) {
				Request prev = request.get();
				if (prev == null || !prev.pose().equals(p)) {
					request.set(new Request(p));
					lastSubmitNs = now;
				}
			}
		}
		Done d = done.getAndSet(null);
		if (d != null) {
			NativeImage img = texture.getPixels();
			for (int y = 0; y < imgH; y++) {
				for (int x = 0; x < imgW; x++) {
					img.setPixel(x, y, d.pixels()[y * imgW + x]);
				}
			}
			texture.upload();
			overlay = d.overlay();
			hasPicture = true;
		}

		// picture
		int top = 30;
		int availH = height - top - 72;
		int availW = width - 24;
		int dw = availW;
		int dh = dw * 9 / 16;
		if (dh > availH) {
			dh = availH;
			dw = dh * 16 / 9;
		}
		picX = cx - dw / 2;
		picY = top;
		picW = dw;
		picH = dh;
		g.fill(picX - 2, picY - 2, picX + dw + 2, picY + dh + 2, 0xFF000000);
		if (hasPicture) {
			g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE, picX, picY, 0f, 0f, dw, dh, imgW, imgH, imgW, imgH);
			double sx = dw / (double) imgW, sy = dh / (double) imgH;
			int shown = 0;
			for (ReplayView.Label l : overlay.labels) {
				int lx = picX + (int) (l.x() * sx), ly = picY + (int) (l.y() * sy);
				if (lx < picX || lx > picX + dw || ly < picY || ly > picY + dh || shown++ > 24) {
					continue;
				}
				g.drawCenteredString(font, Component.literal(l.text()), lx, ly - 4, 0xFF000000 | l.rgb());
			}
			int fy = picY + 4;
			int from = Math.max(0, overlay.feed.size() - 5);
			for (int i = from; i < overlay.feed.size(); i++) {
				g.drawString(font, Component.literal(font.plainSubstrByWidth(overlay.feed.get(i), dw - 10)), picX + 4, fy, 0xFFFFE080);
				fy += 10;
			}
		}

		// timeline with event ticks
		barX = picX;
		barW = dw;
		barY = picY + dh + 8;
		g.fill(barX, barY, barX + barW, barY + 8, 0xFF333333);
		int frames = Math.max(2, view.frameCount());
		int first = view.clip.frames.get(0).tick();
		for (ReplayData.Event ev : view.clip.events) {
			int ex = barX + (int) (barW * (ev.tick() - first) / (double) (frames - 1));
			int col = ev.type() == ReplayData.FLAG ? 0xFFFF5555 : ev.type() == ReplayData.HIT ? 0xFFDDDD55 : 0xFF55AAFF;
			if (ex >= barX && ex < barX + barW) {
				g.fill(ex, barY, ex + 1, barY + 8, col);
			}
		}
		g.fill(barX, barY + 6, barX + (int) (barW * view.progress()), barY + 8, 0xFF55CC55);
		int hx = barX + (int) (barW * view.progress());
		g.fill(hx - 1, barY - 2, hx + 1, barY + 10, 0xFFFFFFFF);
		g.drawString(font, String.format("%.1f / %.1fs   W A S D move   E / Q up / down   Shift fast   drag = look   Tab = next player",
			view.tick / ReplayData.TPS, view.durationSeconds()), barX, barY + 12, 0xFF888888);

		playBtn.setMessage(Component.literal(view.playing ? "Pause" : "Play"));
		speedBtn.setMessage(Component.literal("Speed " + (view.speed < 1 ? String.valueOf(view.speed) : String.valueOf((int) view.speed)) + "x"));
		viewBtn.setMessage(Component.literal("View: " + (view.mode == ReplayView.Mode.POV ? "Their eyes" : view.mode == ReplayView.Mode.FOLLOW ? "Follow" : "Free")));
		targetBtn.setMessage(Component.literal(font.plainSubstrByWidth(view.clip.nameOf(view.targetId), 100)));
		raysBtn.setMessage(Component.literal("Aim rays: " + (CheatConfig.get().replayRays ? "ON" : "OFF")));
	}

	// ------------------------------------------------------------------ input

	@Override
	public boolean keyPressed(KeyEvent event) {
		int k = event.key();
		down.add(k);
		if (view != null) {
			if (k == GLFW.GLFW_KEY_SPACE) {
				view.playing = !view.playing;
				return true;
			}
			if (k == GLFW.GLFW_KEY_LEFT) {
				view.seekSeconds(-5);
				return true;
			}
			if (k == GLFW.GLFW_KEY_RIGHT) {
				view.seekSeconds(5);
				return true;
			}
			if (k == GLFW.GLFW_KEY_TAB) {
				view.cycleTarget(1);
				return true;
			}
			if (k == GLFW.GLFW_KEY_V) {
				view.cycleMode();
				return true;
			}
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		down.remove(event.key());
		return super.keyReleased(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mx = event.x(), my = event.y();
		if (view != null && event.button() == 0 && mx >= barX && mx <= barX + barW && my >= barY - 4 && my <= barY + 11) {
			view.seekProgress((mx - barX) / barW);
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (view != null && mx(event) >= picX && mx(event) <= picX + picW && my(event) >= picY && my(event) <= picY + picH) {
			if (view.mode == ReplayView.Mode.POV) {
				view.goTo(ReplayView.Mode.FREE, view.targetId);
			}
			view.look(dragX * 0.2, dragY * 0.2);
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	private static double mx(MouseButtonEvent e) {
		return e.x();
	}

	private static double my(MouseButtonEvent e) {
		return e.y();
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (view != null) {
			view.zoom(scrollY);
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public void removed() {
		closed = true;
		if (texture != null) {
			minecraft.getTextureManager().release(TEXTURE);
			texture = null;
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		minecraft.setScreen(parent);
	}
}
