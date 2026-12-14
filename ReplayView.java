package com.cheatclip.replay;

import com.cheatclip.replay.ReplayData.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Playback state and scene drawing for a replay. Two halves so rendering can live on its own thread:
 * <ul>
 * <li>{@link #update} - main thread, cheap: time, free-camera movement, picks the camera {@link Pose};</li>
 * <li>{@link #draw} - any thread: turns clip + pose into pixels and a list of text labels. Reads only immutable data.</li>
 * </ul>
 */
public final class ReplayView {
	public enum Mode { FREE, FOLLOW, POV }

	/** Everything the renderer needs. Immutable. */
	public record Pose(double x, double y, double z, double yaw, double pitch, double tick, int targetId, Mode mode, int hideId, boolean rays) {}

	public record Label(float x, float y, String text, int rgb) {}

	public static final class Overlay {
		public final List<Label> labels = new ArrayList<>();
		public final List<String> feed = new ArrayList<>(); // newest last: recent hits / flags
	}

	public final Clip clip;
	public final Raster.Terrain terrain;
	private final int ticks;
	private final int[] frameIndexByTick;
	private final int meId, suspectId;

	// state (main thread)
	public double tick;
	public boolean playing = true;
	public double speed = 1.0;
	public Mode mode = Mode.POV;
	public int targetId;
	public double camX, camY, camZ, camYaw, camPitch;
	public double followDist = 4.0;
	public double fov = 75;
	public double renderDistance = 64;
	public boolean rays = true;

	public ReplayView(Clip clip) {
		this.clip = clip;
		this.terrain = Raster.buildTerrain(clip);
		this.ticks = clip.frames.size();
		this.meId = clip.meId();
		this.suspectId = clip.suspectId();
		int first = clip.frames.isEmpty() ? 0 : clip.frames.get(0).tick();
		int last = clip.frames.isEmpty() ? 0 : clip.frames.get(clip.frames.size() - 1).tick();
		this.frameIndexByTick = new int[Math.max(1, last - first + 1)];
		java.util.Arrays.fill(frameIndexByTick, -1);
		for (int i = 0; i < clip.frames.size(); i++) {
			frameIndexByTick[clip.frames.get(i).tick() - first] = i;
		}
		this.targetId = suspectId >= 0 ? suspectId : meId;
		// start looking from the recording player's view, a little behind
		goTo(Mode.POV, meId >= 0 ? meId : targetId);
		// the suspect is where the interesting part is: start the time line at 0
		tick = 0;
	}

	public int meId() {
		return meId;
	}

	public int suspectId() {
		return suspectId;
	}

	public int frameCount() {
		return ticks;
	}

	public double durationSeconds() {
		return ticks / (double) ReplayData.TPS;
	}

	public double progress() {
		return ticks <= 1 ? 0 : tick / (ticks - 1);
	}

	public void seekProgress(double p) {
		tick = Math.max(0, Math.min(ticks - 1, p * (ticks - 1)));
	}

	public void seekSeconds(double delta) {
		tick = Math.max(0, Math.min(ticks - 1, tick + delta * ReplayData.TPS));
	}

	/** Ids that can be followed, recording player first, then the suspect, then everyone else. */
	public List<Integer> targets() {
		List<Integer> out = new ArrayList<>();
		if (meId >= 0) out.add(meId);
		if (suspectId >= 0 && suspectId != meId) out.add(suspectId);
		for (Info i : clip.infos.values()) {
			if (!out.contains(i.id()) && "player".equals(i.type())) {
				out.add(i.id());
			}
		}
		return out;
	}

	public void cycleTarget(int dir) {
		List<Integer> t = targets();
		if (t.isEmpty()) {
			return;
		}
		int i = t.indexOf(targetId);
		targetId = t.get(Math.floorMod(i + dir, t.size()));
		if (mode == Mode.FREE) {
			mode = Mode.FOLLOW;
		}
	}

	public void cycleMode() {
		goTo(mode == Mode.FREE ? Mode.FOLLOW : mode == Mode.FOLLOW ? Mode.POV : Mode.FREE, targetId);
	}

	/** Switch camera mode; free mode starts where the current camera is. */
	public void goTo(Mode m, int target) {
		Pose p = pose();
		if (m == Mode.FREE && p != null) {
			camX = p.x();
			camY = p.y();
			camZ = p.z();
			camYaw = p.yaw();
			camPitch = p.pitch();
		}
		mode = m;
		targetId = target;
		if (m == Mode.FREE && p == null) {
			Ent e = entAt(target, tick);
			if (e != null) {
				camX = e.x();
				camY = e.y() + 3;
				camZ = e.z() - 4;
				camYaw = 0;
				camPitch = 20;
			}
		}
	}

	// ------------------------------------------------------------------ main-thread update

	/** Advance time by dt seconds and move the free camera. fwd/strafe/up are -1..1. */
	public void update(double dt, double fwd, double strafe, double up, boolean fast) {
		if (playing) {
			tick += dt * ReplayData.TPS * speed;
			if (tick >= ticks - 1) {
				tick = ticks - 1;
				playing = false;
			}
		}
		if (mode == Mode.FREE) {
			double sp = (fast ? 18 : 6) * dt;
			double yaw = Math.toRadians(camYaw), pitch = Math.toRadians(camPitch);
			double fx = -Math.sin(yaw) * Math.cos(pitch), fy = -Math.sin(pitch), fz = Math.cos(yaw) * Math.cos(pitch);
			double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
			camX += (fx * fwd + rx * strafe) * sp;
			camY += (fy * fwd + up) * sp;
			camZ += (fz * fwd + rz * strafe) * sp;
		}
	}

	public void look(double dYaw, double dPitch) {
		if (mode == Mode.FOLLOW) {
			followYawOffset += dYaw;
			followPitch = Math.max(-80, Math.min(80, followPitch + dPitch));
		} else {
			camYaw += dYaw;
			camPitch = Math.max(-90, Math.min(90, camPitch + dPitch));
		}
	}

	private double followYawOffset, followPitch = 20;

	public void zoom(double d) {
		followDist = Math.max(1.5, Math.min(20, followDist - d * 0.5));
	}

	/** Current camera pose for the renderer (null only for an empty clip). */
	public Pose pose() {
		if (ticks == 0) {
			return null;
		}
		switch (mode) {
			case FREE:
				return new Pose(camX, camY, camZ, camYaw, camPitch, tick, targetId, mode, -1, rays);
			case POV: {
				Ent e = entAt(targetId, tick);
				if (e == null) {
					return new Pose(camX, camY, camZ, camYaw, camPitch, tick, targetId, mode, -1, rays);
				}
				double eye = e.has(ReplayData.SNEAK) ? 1.27 : 1.62;
				return new Pose(e.x(), e.y() + eye, e.z(), e.head(), e.pitch(), tick, targetId, mode, targetId, rays);
			}
			default: {
				Ent e = entAt(targetId, tick);
				if (e == null) {
					return new Pose(camX, camY, camZ, camYaw, camPitch, tick, targetId, mode, -1, rays);
				}
				double yawDeg = e.head() + 180 + followYawOffset; // starts behind the player
				double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(followPitch);
				// camera sits on a sphere around the head, looking at it
				double tx = e.x(), ty = e.y() + 1.4, tz = e.z();
				double dx = Math.sin(yaw) * Math.cos(pitch), dy = Math.sin(pitch), dz = -Math.cos(yaw) * Math.cos(pitch);
				double px = tx - dx * followDist, py = ty + dy * followDist, pz = tz - dz * followDist;
				double lookYaw = Math.toDegrees(Math.atan2(-(tx - px), tz - pz));
				double lookPitch = -Math.toDegrees(Math.atan2(ty - py, Math.hypot(tx - px, tz - pz)));
				return new Pose(px, py, pz, lookYaw, lookPitch, tick, targetId, mode, -1, rays);
			}
		}
	}

	// ------------------------------------------------------------------ data lookup

	private Frame frame(int i) {
		return clip.frames.get(Math.max(0, Math.min(ticks - 1, i)));
	}

	/** Entity state at a (fractional) tick, interpolated between frames. */
	public Ent entAt(int id, double t) {
		if (ticks == 0) {
			return null;
		}
		int i = (int) Math.floor(t);
		double f = t - i;
		Ent a = find(frame(i), id);
		Ent b = find(frame(i + 1), id);
		if (a == null) {
			return b == null ? null : b;
		}
		if (b == null || f <= 0) {
			return a;
		}
		return new Ent(id, (float) (a.x() + (b.x() - a.x()) * f), (float) (a.y() + (b.y() - a.y()) * f),
			(float) (a.z() + (b.z() - a.z()) * f), lerpAngle(a.yaw(), b.yaw(), f), lerpAngle(a.head(), b.head(), f),
			(float) (a.pitch() + (b.pitch() - a.pitch()) * f), a.flags(), a.hp(), a.item());
	}

	private static Ent find(Frame f, int id) {
		for (Ent e : f.ents()) {
			if (e.id() == id) {
				return e;
			}
		}
		return null;
	}

	private static float lerpAngle(float a, float b, double f) {
		double d = ((b - a) % 360 + 540) % 360 - 180;
		return (float) (a + d * f);
	}

	private boolean swungRecently(int id, int tickIdx) {
		for (int k = 0; k < 4; k++) {
			Ent e = find(frame(tickIdx - k), id);
			if (e != null && e.has(ReplayData.SWING)) {
				return true;
			}
		}
		return false;
	}

	// ------------------------------------------------------------------ drawing (worker thread)

	public Overlay draw(Raster r, Pose p) {
		Overlay ov = new Overlay();
		r.begin(p.x(), p.y(), p.z(), p.yaw(), p.pitch(), fov, 0x6FA8DC, 0xBFD9F2);
		r.drawTerrain(terrain, renderDistance);
		if (ticks == 0) {
			return ov;
		}
		int ti = (int) Math.floor(p.tick());
		double[] sc = new double[3];
		Frame f0 = frame(ti);
		for (Ent e0 : f0.ents()) {
			int id = e0.id();
			if (id == p.hideId()) {
				continue;
			}
			Ent e = entAt(id, p.tick());
			if (e == null) {
				continue;
			}
			Info info = clip.infos.get(id);
			boolean player = info != null && "player".equals(info.type());
			int color = colorFor(id, info);
			if (e.has(ReplayData.HURT)) {
				color = Raster.lerp(color, 0xFF2020, 0.55);
			}
			double dist = Math.sqrt((e.x() - p.x()) * (e.x() - p.x()) + (e.y() - p.y()) * (e.y() - p.y()) + (e.z() - p.z()) * (e.z() - p.z()));
			if (dist > renderDistance) {
				continue;
			}
			if (player) {
				drawPlayer(r, e, color, swungRecently(id, ti), id == suspectId);
			} else {
				double w = info == null ? 0.6 : info.w(), h = info == null ? 1.0 : info.h();
				r.box(e.x(), e.y() + h / 2, e.z(), w / 2, h / 2, w / 2, e.yaw(), 0, color, Raster.scale(color, 0.55));
			}
			String name = info == null ? "#" + id : info.name();
			double h = info == null ? 1.8 : info.h();
			if (r.project(e.x(), e.y() + h + 0.35, e.z(), sc)) {
				String text = player ? String.format("%s  %.0f", name, e.hp() / 2.0) + "♥" : name;
				ov.labels.add(new Label((float) sc[0], (float) sc[1], text, id == suspectId ? 0xFF6060 : id == meId ? 0x70FF70 : 0xFFFFFF));
			}
		}

		// aim rays: where each nearby player is looking (the suspect always, the others only when they swing)
		for (Ent e0 : p.rays() ? f0.ents() : new Ent[0]) {
			Info info = clip.infos.get(e0.id());
			if (info == null || !"player".equals(info.type()) || e0.id() == p.hideId()) {
				continue;
			}
			boolean show = e0.id() == suspectId || e0.has(ReplayData.SWING);
			if (!show) {
				continue;
			}
			Ent e = entAt(e0.id(), p.tick());
			double yaw = Math.toRadians(e.head()), pitch = Math.toRadians(e.pitch());
			double len = 4.5;
			double ex = e.x(), ey = e.y() + (e.has(ReplayData.SNEAK) ? 1.27 : 1.62), ez = e.z();
			r.line(ex, ey, ez, ex - Math.sin(yaw) * Math.cos(pitch) * len, ey - Math.sin(pitch) * len, ez + Math.cos(yaw) * Math.cos(pitch) * len,
				e.has(ReplayData.SWING) ? 0xFFE040 : 0xFF5050);
		}

		// recent events as a feed (last 3 seconds before the current time)
		int now = clip.frames.get(Math.min(ticks - 1, ti)).tick();
		for (Event ev : clip.events) {
			if (ev.tick() > now || now - ev.tick() > 3 * ReplayData.TPS) {
				continue;
			}
			ov.feed.add(describe(ev));
		}
		return ov;
	}

	public String describe(Event ev) {
		String a = clip.nameOf(ev.a());
		switch (ev.type()) {
			case ReplayData.HIT: return String.format("%s hit %s  (reach %.2f)", a, clip.nameOf(ev.b()), ev.val());
			case ReplayData.FLAG: return a + ": " + ev.text();
			case ReplayData.POP: return a + " popped a totem";
			case ReplayData.DEATH: return a + " died";
			default: return ev.text();
		}
	}

	private int colorFor(int id, Info info) {
		if (id == meId) return 0x40C040;
		if (id == suspectId) return 0xE04848;
		int hsh = id * 0x9E3779B1;
		boolean player = info != null && "player".equals(info.type());
		if (!player) {
			int h2 = info == null ? hsh : info.type().hashCode() * 0x9E3779B1;
			return 0x606060 | ((h2 >> 3) & 0x5F5F5F);
		}
		float hue = ((hsh >>> 8) & 0xFF) / 255f;
		return java.awt.Color.HSBtoRGB(hue, 0.5f, 0.9f) & 0xFFFFFF;
	}

	private void drawPlayer(Raster r, Ent e, int color, boolean swinging, boolean suspect) {
		double sneak = e.has(ReplayData.SNEAK) ? -0.18 : 0;
		if (e.has(ReplayData.DEAD)) {
			r.box(e.x(), e.y() + 0.15, e.z(), 0.4, 0.15, 0.9, e.yaw(), 0, Raster.scale(color, 0.4), Raster.scale(color, 0.3));
			return;
		}
		int dark = Raster.scale(color, 0.7);
		int skin = 0xE8B890;
		double yaw = e.yaw();
		// legs, torso, head
		r.box(e.x(), e.y() + 0.36, e.z(), 0.2, 0.36, 0.1, yaw, 0, dark, dark);
		r.box(e.x(), e.y() + 1.02 + sneak, e.z(), 0.25, 0.30, 0.12, yaw, 0, color, color);
		r.box(e.x(), e.y() + 1.55 + sneak, e.z(), 0.25, 0.25, 0.25, e.head(), e.pitch(), skin, 0x3A2A20);
		// right arm with the held item; swings forward for a few ticks after a swing
		double s = Math.sin(Math.toRadians(yaw)), c = Math.cos(Math.toRadians(yaw));
		double rxw = -c, rzw = -s, fxw = -s, fzw = c;
		double ax = e.x() + rxw * 0.37, az = e.z() + rzw * 0.37;
		double armPitch = swinging ? -70 : (e.has(ReplayData.BLOCK) || e.has(ReplayData.USING) ? -50 : 0);
		double reach = swinging ? 0.45 : e.has(ReplayData.BLOCK) ? 0.3 : 0.0;
		r.box(ax + fxw * reach * 0.6, e.y() + 1.02 + sneak + (swinging ? 0.15 : 0), az + fzw * reach * 0.6, 0.08, 0.3, 0.08, yaw, armPitch, color, color);
		int itemColor = itemColor(e.item());
		if (itemColor >= 0) {
			double len = itemLength(e.item());
			r.box(ax + fxw * (0.15 + reach), e.y() + 1.0 + sneak + (swinging ? 0.25 : 0), az + fzw * (0.15 + reach),
				0.04, 0.04, len / 2, yaw, swinging ? -35 : 0, itemColor, itemColor);
		}
		// left arm
		r.box(e.x() - rxw * 0.37, e.y() + 1.02 + sneak, e.z() - rzw * 0.37, 0.08, 0.3, 0.08, yaw, 0, color, color);
	}

	static int itemColor(String item) {
		if (item == null || item.isEmpty()) return -1;
		if (item.contains("sword")) return 0xC8D4DC;
		if (item.contains("mace")) return 0x6A6A78;
		if (item.endsWith("_axe")) return 0x9A6A30;
		if (item.contains("spear") || item.contains("trident")) return 0x70B0A0;
		if (item.contains("totem")) return 0xF0C840;
		if (item.contains("bow")) return 0x8B5A2B;
		if (item.contains("pearl")) return 0x2A8A6A;
		if (item.contains("potion")) return 0xC040A0;
		if (item.contains("apple") || item.contains("gapple")) return 0xE8C040;
		return 0x9070D0;
	}

	static double itemLength(String item) {
		if (item.contains("sword") || item.contains("spear") || item.contains("trident")) return 0.7;
		if (item.contains("mace") || item.endsWith("_axe")) return 0.6;
		return 0.3;
	}
}
