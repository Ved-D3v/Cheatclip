package net.minecraft.world.item;
public class ItemStack {
	public static final ItemStack EMPTY = new ItemStack(null);
	private final Item item;
	public ItemStack(Item i) { item = i; }
	public boolean isEmpty() { return item == null; }
	public Item getItem() { return item; }
}
