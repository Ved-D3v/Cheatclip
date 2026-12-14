package com.cheatclip.clip;

import com.cheatclip.config.CheatConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** The only thing the player is told when a clip is made: a small pop-up, like an advancement. */
public final class Notifier {
	private Notifier() {
	}

	public static void clipSaved() {
		if (!CheatConfig.get().savedToast) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		mc.getToastManager().addToast(new SystemToast(SystemToast.SystemToastId.UNSECURE_SERVER_WARNING,
			Component.literal("CheatClip"), Component.literal("Clip saved")));
	}
}
