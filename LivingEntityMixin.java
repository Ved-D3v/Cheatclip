package com.cheatclip.mixin;

import com.cheatclip.detect.Engine;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Read-only observers on client-side entity methods that the packet handlers call
 * (swing, equipment change, entity event, damage event). Using these instead of the packet
 * classes keeps the mod independent of packet accessor names. Nothing is cancelled or modified.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

	@Inject(method = "swing(Lnet/minecraft/world/InteractionHand;Z)V", at = @At("HEAD"), require = 0)
	private void cheatclip$swing(InteractionHand hand, boolean sendToSwingingEntity, CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (self.level().isClientSide()) {
			Engine.hook(1);
			Engine.onSwing(self.getId(), 0);
		}
	}

	@Inject(method = "setItemSlot(Lnet/minecraft/world/entity/EquipmentSlot;Lnet/minecraft/world/item/ItemStack;)V",
		at = @At("TAIL"), require = 0)
	private void cheatclip$equip(EquipmentSlot slot, ItemStack stack, CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (!self.level().isClientSide()) {
			return;
		}
		if (slot == EquipmentSlot.MAINHAND) {
			Engine.hook(2);
			Engine.onEquipment(self.getId(), stack, null);
		} else if (slot == EquipmentSlot.OFFHAND) {
			Engine.hook(2);
			Engine.onEquipment(self.getId(), null, stack);
		}
	}

	@Inject(method = "handleEntityEvent(B)V", at = @At("HEAD"), require = 0)
	private void cheatclip$event(byte event, CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (self.level().isClientSide()) {
			Engine.hook(3);
			Engine.onEntityEvent(self, event);
		}
	}

	@Inject(method = "handleDamageEvent(Lnet/minecraft/world/damagesource/DamageSource;)V", at = @At("HEAD"), require = 0)
	private void cheatclip$damage(DamageSource source, CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (self.level().isClientSide()) {
			Engine.hook(4);
			int cause = source.getEntity() == null ? -1 : source.getEntity().getId();
			int direct = source.getDirectEntity() == null ? -1 : source.getDirectEntity().getId();
			Engine.onDamage(self.getId(), cause, direct);
		}
	}
}
