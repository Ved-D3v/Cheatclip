package com.cheatclip.config;

import com.cheatclip.detect.Check;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * User settings, saved to config/cheatclip.json.
 * Defaults are tuned for a low-end ("potato") PC: 480p, 15 fps, JPEG quality 50.
 */
public final class CheatConfig {
	// ---- features (each one has its own switch; recording is shared and general) ----
	/** Detect probable cheaters and clip them. */
	public boolean cheatclipEnabled = true;
	/** Clip good moments (kills, combos, crit chains, totem pops ...) automatically. */
	public boolean autoclipEnabled = true;
	/** The "clip the last N seconds now" key. */
	public boolean manualClipEnabled = true;

	// ---- Autoclip triggers ----
	public boolean autoKill = true;
	public boolean autoCombo = true;
	/** A sword combo must have MORE than this many hits (5 -> clip at 6+). */
	public int comboMoreThan = 5;
	public boolean comboSwordOnly = true;
	public boolean autoCrit = true;
	/** Crit hits in a row needed for a "crit chain". */
	public int critChain = 3;
	public boolean autoPop = true;
	/** Totem pops on the same opponent (within 20 s) needed for a clip. */
	public int popsNeeded = 1;
	public boolean autoClutch = true;
	/** A kill while you are at or below this many health points (2 per heart) counts as a clutch. */
	public int clutchHp = 6;
	public boolean autoMace = true;
	/** A mace hit after falling at least this many blocks. */
	public int maceFall = 4;
	public boolean autoMulti = true;
	/** Minimum seconds between Autoclip clips (kills ignore it). */
	public int autoCooldownSeconds = 10;

	// ---- recording ----
	/** "replay" = world replay with a free camera (cheap, default); "video" = screen recording (AVI). */
	public String recordMode = "replay";
	/** Replay viewer: render height in pixels (16:9), frame-rate cap, how far it draws, aim rays on/off. */
	public int replayHeight = 270;
	public int replayFps = 30;
	public int replayDistance = 64;
	public boolean replayRays = true;
	public int clipSeconds = 30;
	public int postRollSeconds = 2;
	public int fps = 15;
	public int height = 480;
	public int jpegQuality = 50;
	/** Hard cap for the in-RAM ring buffer so a high-quality preset can never eat all memory. */
	public int maxRingMb = 96;

	// ---- detection ----
	/** 0 = low (few false positives), 1 = medium, 2 = high (flags sooner). */
	public int sensitivity = 1;
	/** Write every raw flag (even ones too weak to trigger a clip) to logs/latest.log. Never to chat. */
	public boolean debug = false;
	/** Players this close to you always count as "in your fight". */
	public int involvedRadius = 6;
	/** Only count hit-based checks for fights that involve you. */
	public boolean involvedOnly = true;
	public int watchRadius = 32;
	/** Below this server TPS nothing is flagged (lag makes timing checks meaningless). */
	public double minTps = 16.0;
	public int cooldownSeconds = 60;
	public double reachMargin = 0.35;
	/** Before saving a clip, re-check the suspect's ping, your ping and the server TPS. */
	public boolean confirmWithPingTps = true;
	/** How long (seconds) ping/TPS are watched after a suspicion before the clip is confirmed. */
	public int confirmSeconds = 3;
	/** Ping above this (ms, either player) means the evidence is not trusted. */
	public int maxPingMs = 400;

	// ---- alerts ----
	/** The "Clip saved" pop-up. This is the only notification; nothing about the player or the cheat is shown. */
	public boolean savedToast = true;

	public Map<String, Boolean> checks = new LinkedHashMap<>();
	/** Learned strictness per check (by enum name), changed by the "False flag" / "Correct" clip buttons. */
	public Map<String, Double> checkBias = new LinkedHashMap<>();

	public double biasOf(Check c) {
		return checkBias == null ? 0 : checkBias.getOrDefault(c.name(), 0.0);
	}

	/** False flag = stricter for that check, correct = slightly more sensitive. Range -1..4. */
	public void learn(String checkLabel, boolean falseFlag) {
		if (checkBias == null) {
			checkBias = new LinkedHashMap<>();
		}
		for (Check c : Check.values()) {
			if (c.label.equals(checkLabel)) {
				double b = biasOf(c) + (falseFlag ? 0.5 : -0.2);
				checkBias.put(c.name(), Math.max(-1.0, Math.min(4.0, b)));
			}
		}
	}

	// ------------------------------------------------------------------

	public record Preset(String name, int height, int fps, int quality) {}

	public static final Preset[] PRESETS = {
		new Preset("Ultra Potato", 360, 10, 40),
		new Preset("Potato (default)", 480, 15, 50),
		new Preset("Balanced", 720, 20, 65),
		new Preset("High", 1080, 30, 80),
	};

	public static final int[] HEIGHTS = {240, 360, 480, 720, 1080};
	public static final int[] FPS_VALUES = {5, 10, 15, 20, 30};
	public static final int[] QUALITIES = {30, 40, 50, 60, 70, 80, 90};
	public static final int[] REPLAY_HEIGHTS = {180, 270, 360, 480};
	public static final int[] REPLAY_FPS = {10, 15, 20, 30, 45, 60};
	public static final int[] REPLAY_DISTANCES = {32, 48, 64, 96};
	public static final int[] LENGTHS = {10, 15, 20, 30, 45, 60};

	private static CheatConfig instance = new CheatConfig();
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public static CheatConfig get() {
		return instance;
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("cheatclip.json");
	}

	public static void load() {
		Path f = file();
		if (Files.exists(f)) {
			try {
				CheatConfig c = GSON.fromJson(Files.readString(f), CheatConfig.class);
				if (c != null) {
					instance = c;
				}
			} catch (Exception e) {
				System.err.println("[CheatClip] Could not read config, using defaults: " + e);
			}
		}
		if (instance.checks == null) {
			instance.checks = new LinkedHashMap<>();
		}
		instance.clamp();
		save();
	}

	public static void save() {
		try {
			Files.writeString(file(), GSON.toJson(instance));
		} catch (IOException e) {
			System.err.println("[CheatClip] Could not save config: " + e);
		}
	}

	private void clamp() {
		clipSeconds = Math.max(5, Math.min(120, clipSeconds));
		postRollSeconds = Math.max(0, Math.min(10, postRollSeconds));
		fps = Math.max(1, Math.min(60, fps));
		height = Math.max(144, Math.min(2160, height));
		jpegQuality = Math.max(10, Math.min(95, jpegQuality));
		maxRingMb = Math.max(16, Math.min(1024, maxRingMb));
		sensitivity = Math.max(0, Math.min(2, sensitivity));
		confirmSeconds = Math.max(1, Math.min(10, confirmSeconds));
		maxPingMs = Math.max(100, Math.min(2000, maxPingMs));
		if (checkBias == null) {
			checkBias = new LinkedHashMap<>();
		}
		if (recordMode == null || !(recordMode.equals("video") || recordMode.equals("replay"))) {
			recordMode = "replay";
		}
		replayHeight = Math.max(120, Math.min(720, replayHeight));
		replayFps = Math.max(5, Math.min(60, replayFps));
		replayDistance = Math.max(16, Math.min(128, replayDistance));
		comboMoreThan = Math.max(1, Math.min(30, comboMoreThan));
		critChain = Math.max(2, Math.min(20, critChain));
		popsNeeded = Math.max(1, Math.min(5, popsNeeded));
		clutchHp = Math.max(1, Math.min(19, clutchHp));
		maceFall = Math.max(1, Math.min(30, maceFall));
		autoCooldownSeconds = Math.max(0, Math.min(120, autoCooldownSeconds));
		watchRadius = Math.max(8, Math.min(128, watchRadius));
	}

	public boolean isEnabled(Check c) {
		return checks.getOrDefault(c.name(), Boolean.TRUE);
	}

	public void setEnabled(Check c, boolean value) {
		checks.put(c.name(), value);
	}

	public String presetName() {
		for (Preset p : PRESETS) {
			if (p.height() == height && p.fps() == fps && p.quality() == jpegQuality) {
				return p.name();
			}
		}
		return "Custom";
	}

	public void nextPreset() {
		int next = 0;
		for (int i = 0; i < PRESETS.length; i++) {
			Preset p = PRESETS[i];
			if (p.height() == height && p.fps() == fps && p.quality() == jpegQuality) {
				next = (i + 1) % PRESETS.length;
				break;
			}
		}
		Preset p = PRESETS[next];
		height = p.height();
		fps = p.fps();
		jpegQuality = p.quality();
	}

	/** Cycle to the next value in a list (wraps around). */
	public static int cycle(int[] values, int current) {
		for (int v : values) {
			if (v > current) {
				return v;
			}
		}
		return values[0];
	}

	/** Rough RAM use of the ring buffer for the current settings, in MB. */
	public int estimatedRamMb() {
		if (replayMode()) {
			return 8; // packets of state, not pictures
		}
		double w = height * 16.0 / 9.0;
		double bytesPerPixel = 0.03 + 0.16 * (jpegQuality / 100.0);
		double perFrame = w * height * bytesPerPixel;
		double mb = perFrame * fps * (clipSeconds + postRollSeconds + 3) / (1024.0 * 1024.0);
		return (int) Math.min(maxRingMb, Math.ceil(mb));
	}

	public boolean replayMode() {
		return !"video".equals(recordMode);
	}

	public void toggleMode() {
		recordMode = replayMode() ? "video" : "replay";
	}

	/** The screen recorder only needs to run if something can use the footage. */
	public boolean recordingNeeded() {
		return cheatclipEnabled || autoclipEnabled || manualClipEnabled;
	}

	public boolean heavy() {
		return height >= 720 || fps >= 30;
	}
}
