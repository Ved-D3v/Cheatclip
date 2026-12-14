package net.minecraft.world.entity;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.ItemStack;
public class LivingEntity extends Entity {
	public ItemStack mainHand = ItemStack.EMPTY, offHand = ItemStack.EMPTY;
	public boolean swinging; public int swingTime, hurtTime, hurtDuration = 10;
	public float health = 20f, absorption = 0f;
	public float getHealth() { return health; }
	public float getAbsorptionAmount() { return absorption; }
	public boolean blocking, fallFlying, climbing;
	public String name = "x";
	public boolean isFallFlying() { return fallFlying; }
	public boolean onClimbable() { return climbing; }
	public boolean isAutoSpinAttack() { return false; }
	public boolean isBlocking() { return blocking; }
	public java.util.Set<Object> effects = new java.util.HashSet<>();
	public boolean usingItem, sprinting;
	public boolean isUsingItem() { return usingItem; }
	public boolean isSprinting() { return sprinting; }
	public boolean hasEffect(Holder<MobEffect> e) { return effects.contains(e); }
	public ItemStack getMainHandItem() { return mainHand; }
	public ItemStack getOffhandItem() { return offHand; }
	public Component getName() { return Component.literal(name); }
}
