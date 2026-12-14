package com.cheatclip.clip;

import com.cheatclip.config.CheatConfig;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

/** Turns a trigger into a saved clip (last N seconds + short post-roll) without touching the render thread. */
public final class ClipManager {
	public record ClipFile(Path avi, Path json, ClipMeta meta, long modified) {}

	private record Pending(long triggerNs, long saveAtNs, ClipMeta meta, int triggerTick) {}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final List<Pending> PENDING = new ArrayList<>(); // main thread only
	private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "CheatClip-Writer");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private ClipManager() {}

	public static Path dir() {
		Path d = FabricLoader.getInstance().getGameDir().resolve("cheatclips");
		try {
			Files.createDirectories(d);
		} catch (IOException ignored) {
		}
		return d;
	}

	/** Queue a clip. The save happens after the configured post-roll so the aftermath is included. */
	public static void request(String player, String summary, List<String> checks, List<String> details,
								 int targetPing, int yourPing, double tps) {
		request("cheatclip", player, summary, checks, details, targetPing, yourPing, tps);
	}

	/** Same as above for clips that are not about cheating ("autoclip" / "manual"). */
	public static void request(String source, String player, String summary, List<String> checks, List<String> details,
								 int targetPing, int yourPing, double tps) {
		ClipMeta m = new ClipMeta();
		m.source = source;
		m.player = player;
		m.summary = summary;
		m.checks = new ArrayList<>(checks);
		m.details = new ArrayList<>(details);
		m.timeMs = System.currentTimeMillis();
		m.targetPingMs = targetPing;
		m.yourPingMs = yourPing;
		m.tps = Math.round(tps * 10.0) / 10.0;
		long now = System.nanoTime();
		long post = CheatConfig.get().postRollSeconds * 1_000_000_000L;
		PENDING.add(new Pending(now, now + post, m, com.cheatclip.replay.ReplayRecorder.tickNow()));
	}

	/** Called every client tick on the main thread. */
	public static void tick(long nowNs) {
		if (PENDING.isEmpty()) {
			return;
		}
		for (int i = PENDING.size() - 1; i >= 0; i--) {
			Pending p = PENDING.get(i);
			if (nowNs < p.saveAtNs()) {
				continue;
			}
			PENDING.remove(i);
			CheatConfig c = CheatConfig.get();
			if (c.replayMode()) {
				int ticks = (c.clipSeconds + c.postRollSeconds) * com.cheatclip.replay.ReplayData.TPS;
				com.cheatclip.replay.ReplayData.Clip clip =
					com.cheatclip.replay.ReplayRecorder.snapshot(ticks, p.meta().player, p.meta().summary);
				if (clip == null || clip.frames.isEmpty()) {
					com.cheatclip.Log.info("Nothing was recorded yet, replay clip not saved.");
					continue;
				}
				WRITER.execute(() -> writeReplay(p.meta(), clip));
				continue;
			}
			long from = p.triggerNs() - c.clipSeconds * 1_000_000_000L;
			List<Frame> frames = Recorder.snapshot(from, p.saveAtNs());
			if (frames.isEmpty()) {
				com.cheatclip.Log.info("No frames were buffered, clip not saved.");
				continue;
			}
			WRITER.execute(() -> write(p.meta(), frames));
		}
	}

	private static String baseName(ClipMeta meta) {
		String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date(meta.timeMs));
		String safe = meta.player.replaceAll("[^A-Za-z0-9_]", "");
		return stamp + "_" + (safe.isEmpty() ? "clip" : safe);
	}

	private static void writeReplay(ClipMeta meta, com.cheatclip.replay.ReplayData.Clip clip) {
		try {
			String base = baseName(meta);
			Path file = dir().resolve(base + ".ccreplay");
			Path json = dir().resolve(base + ".json");
			try (java.io.OutputStream out = Files.newOutputStream(file)) {
				com.cheatclip.replay.ReplayData.write(out, clip);
			}
			meta.type = "replay";
			meta.frames = clip.frames.size();
			meta.fps = com.cheatclip.replay.ReplayData.TPS;
			meta.seconds = Math.round(clip.seconds() * 10.0) / 10.0;
			Files.writeString(json, GSON.toJson(meta));
			Minecraft.getInstance().execute(Notifier::clipSaved);
		} catch (Throwable t) {
			com.cheatclip.Log.info("Saving replay failed: " + t);
		}
	}

	private static void write(ClipMeta meta, List<Frame> frames) {
		try {
			String base = baseName(meta);
			meta.type = "video";
			Path avi = dir().resolve(base + ".avi");
			Path json = dir().resolve(base + ".json");

			Frame first = frames.get(0);
			Frame last = frames.get(frames.size() - 1);
			double span = (last.tsNs() - first.tsNs()) / 1e9;
			double fps = frames.size() > 1 && span > 0 ? (frames.size() - 1) / span : CheatConfig.get().fps;

			Avi.write(avi, frames, fps);
			meta.frames = frames.size();
			meta.fps = Math.round(fps * 10.0) / 10.0;
			meta.width = first.w();
			meta.height = first.h();
			meta.seconds = Math.round(frames.size() / fps * 10.0) / 10.0;
			Files.writeString(json, GSON.toJson(meta));

			Minecraft.getInstance().execute(Notifier::clipSaved);
		} catch (Throwable t) {
			com.cheatclip.Log.info("Saving clip failed: " + t);
		}
	}

	// ------------------------------------------------------------------ listing

	public static List<ClipFile> list() {
		List<ClipFile> out = new ArrayList<>();
		try (Stream<Path> s = Files.list(dir())) {
			s.filter(p -> p.getFileName().toString().endsWith(".avi") || p.getFileName().toString().endsWith(".ccreplay")).forEach(avi -> {
				String name = avi.getFileName().toString();
				Path json = avi.resolveSibling(name.substring(0, name.lastIndexOf('.')) + ".json");
				ClipMeta meta = null;
				try {
					if (Files.exists(json)) {
						meta = GSON.fromJson(Files.readString(json), ClipMeta.class);
					}
				} catch (Exception ignored) {
				}
				if (meta == null) {
					meta = new ClipMeta();
					meta.player = "unknown";
				}
				long mod = 0;
				try {
					mod = Files.getLastModifiedTime(avi).toMillis();
				} catch (IOException ignored) {
				}
				if (meta.timeMs == 0) {
					meta.timeMs = mod;
				}
				out.add(new ClipFile(avi, json, meta, mod));
			});
		} catch (IOException ignored) {
		}
		out.sort(Comparator.comparingLong(ClipFile::modified).reversed());
		return out;
	}

	/** Write the (edited) sidecar back to disk. */
	public static void saveMeta(ClipFile f) {
		try {
			Files.writeString(f.json(), GSON.toJson(f.meta()));
		} catch (IOException ignored) {
		}
	}

	public static void delete(ClipFile f) {
		try {
			Files.deleteIfExists(f.avi());
			Files.deleteIfExists(f.json());
		} catch (IOException ignored) {
		}
	}
}
