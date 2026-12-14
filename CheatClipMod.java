package com.cheatclip;

import com.cheatclip.clip.ClipManager;
import com.cheatclip.clip.Recorder;
import com.cheatclip.config.CheatConfig;
import com.cheatclip.detect.Engine;
import com.cheatclip.gui.AutoclipScreen;
import com.cheatclip.gui.ClipsScreen;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public final class CheatClipMod implements ClientModInitializer {
	private static final KeyMapping.Category CATEGORY =
		KeyMapping.Category.register(Identifier.fromNamespaceAndPath("cheatclip", "main"));

	private static KeyMapping menuKey;
	private static KeyMapping clipKey;

	@Override
	public void onInitializeClient() {
		System.setProperty("java.awt.headless", "true");
		CheatConfig.load();

		menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.cheatclip.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_BRACKET, CATEGORY));
		clipKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.cheatclip.clip", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_BACKSLASH, CATEGORY));

		// Rolling recorder: runs once per rendered frame, throttled to the configured fps.
		WorldRenderEvents.END_MAIN.register(context -> Recorder.onFrame());

		// Movement checks + pending clip saves, once per client tick.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			Engine.tick();
			com.cheatclip.replay.McCapture.onTick(client);
			handleKeys(client);
		});

		// "CheatClip" (top left) and "Autoclip" (top right) buttons on the title screen. In the pause menu both sit
		// on one row at the top middle.
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			boolean title = screen instanceof TitleScreen;
			if (title || screen instanceof PauseScreen) {
				int cheatX = title ? 6 : scaledWidth / 2 - 95;
				int autoX = title ? scaledWidth - 96 : scaledWidth / 2 + 5;
				Screens.getButtons(screen).add(Button.builder(Component.literal("CheatClip"),
					b -> client.setScreen(new ClipsScreen(screen))).bounds(cheatX, 6, 90, 20).build());
				Screens.getButtons(screen).add(Button.builder(Component.literal("Autoclip"),
					b -> client.setScreen(new AutoclipScreen(screen))).bounds(autoX, 6, 90, 20).build());
			}
		});
	}

	private static void handleKeys(Minecraft mc) {
		while (menuKey.consumeClick()) {
			if (mc.screen == null) {
				mc.setScreen(new ClipsScreen(null));
			}
		}
		while (clipKey.consumeClick()) {
			manualClip(mc);
		}
	}

	/** Clip the last N seconds now (N = clip length in the shared recording settings, 30 by default). */
	public static void manualClip(Minecraft mc) {
		if (mc.player != null && mc.level != null && CheatConfig.get().manualClipEnabled) {
			ClipManager.request("manual", "You", "Manual clip", List.of("manual"), List.of(), 0, 0, Engine.tps());
		}
	}

	/** Name of the manual-clip key as the player has bound it. */
	public static String manualKeyName() {
		return clipKey == null ? "?" : clipKey.getTranslatedKeyMessage().getString();
	}
}
