package net.minecraft.client.player;
import net.minecraft.world.entity.LivingEntity;
public class AbstractClientPlayer extends LivingEntity {
	public boolean creative;
	public boolean isCreative() { return creative; }
}
