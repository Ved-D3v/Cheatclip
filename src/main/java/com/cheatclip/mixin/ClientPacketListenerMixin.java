package com.cheatclip.mixin;

import com.cheatclip.detect.Engine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Read-only listener for the world-time packet (server tick rate). Nothing is modified. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

	@Inject(method = "handleSetTime", at = @At("TAIL"), require = 0)
	private void cheatclip$time(ClientboundSetTimePacket packet, CallbackInfo ci) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isSameThread() && mc.level != null) {
			Engine.hook(0);
			Engine.onTime(mc.level.getGameTime());
		}
	}
}
