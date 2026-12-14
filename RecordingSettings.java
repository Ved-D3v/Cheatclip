package com.cheatclip.gui;

import com.cheatclip.config.CheatConfig;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * The general recording settings, shared by the CheatClip and Autoclip menus (they are the same settings).
 * The rows depend on the recording mode: replay clips have a viewer resolution / FPS / draw distance, video clips
 * have the usual preset / resolution / FPS / quality.
 */
final class RecordingSettings {
	private RecordingSettings() {}

	/** Adds three rows of two buttons starting at y; returns the y after them. */
	static int build(int cx, int y, Consumer<AbstractWidget> add, Runnable changed) {
		CheatConfig c = CheatConfig.get();
		boolean replay = c.replayMode();

		add.accept(button(cx - 155, y, "Recording: " + (replay ? "Replay" : "Video"), () -> {
			c.toggleMode();
			changed.run();
		}));
		if (replay) {
			add.accept(button(cx + 5, y, "Replay view: " + c.replayHeight + "p", () -> {
				c.replayHeight = CheatConfig.cycle(CheatConfig.REPLAY_HEIGHTS, c.replayHeight);
				changed.run();
			}));
			y += 24;
			add.accept(button(cx - 155, y, "View FPS: " + c.replayFps, () -> {
				c.replayFps = CheatConfig.cycle(CheatConfig.REPLAY_FPS, c.replayFps);
				changed.run();
			}));
			add.accept(button(cx + 5, y, "View distance: " + c.replayDistance, () -> {
				c.replayDistance = CheatConfig.cycle(CheatConfig.REPLAY_DISTANCES, c.replayDistance);
				changed.run();
			}));
		} else {
			add.accept(button(cx + 5, y, "Quality preset: " + c.presetName(), () -> {
				c.nextPreset();
				changed.run();
			}));
			y += 24;
			add.accept(button(cx - 155, y, "Resolution: " + c.height + "p", () -> {
				c.height = CheatConfig.cycle(CheatConfig.HEIGHTS, c.height);
				changed.run();
			}));
			add.accept(button(cx + 5, y, "FPS: " + c.fps, () -> {
				c.fps = CheatConfig.cycle(CheatConfig.FPS_VALUES, c.fps);
				changed.run();
			}));
		}
		y += 24;
		add.accept(button(cx - 155, y, "Clip length: " + c.clipSeconds + "s", () -> {
			c.clipSeconds = CheatConfig.cycle(CheatConfig.LENGTHS, c.clipSeconds);
			changed.run();
		}));
		if (replay) {
			add.accept(button(cx + 5, y, "Aim rays: " + (c.replayRays ? "ON" : "OFF"), () -> {
				c.replayRays = !c.replayRays;
				changed.run();
			}));
		} else {
			add.accept(button(cx + 5, y, "Video quality: " + c.jpegQuality + "%", () -> {
				c.jpegQuality = CheatConfig.cycle(CheatConfig.QUALITIES, c.jpegQuality);
				changed.run();
			}));
		}
		return y + 24;
	}

	private static Button button(int x, int y, String label, Runnable action) {
		return Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, 150, 20).build();
	}
}
