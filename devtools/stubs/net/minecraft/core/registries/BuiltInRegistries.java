package net.minecraft.core.registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
public final class BuiltInRegistries {
	public static final Reg ITEM = new Reg();
	public static class Reg { public ResourceLocation getKey(Item i) { return new ResourceLocation(i.path); } }
}
