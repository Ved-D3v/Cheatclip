package com.cheatclip.detect;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** Coarse weapon category, derived from the item id so it also works with modded/newer items. */
public enum Weapon {
	NONE, SWORD, AXE, MACE, SPEAR, OTHER;

	public static Weapon of(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return NONE;
		}
		String p = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		if (p.equals("mace")) {
			return MACE;
		}
		if (p.endsWith("_axe")) {
			return AXE;
		}
		if (p.endsWith("_sword")) {
			return SWORD;
		}
		if (p.endsWith("_spear") || p.equals("trident")) {
			return SPEAR;
		}
		return OTHER;
	}

	public static boolean isTotem(ItemStack stack) {
		return stack != null && !stack.isEmpty()
			&& BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals("totem_of_undying");
	}

	public boolean isWeapon() {
		return this == SWORD || this == AXE || this == MACE || this == SPEAR;
	}
}
