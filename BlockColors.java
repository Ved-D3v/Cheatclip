package com.cheatclip.replay;

import java.util.HashMap;
import java.util.Map;

/** A colour for a block from its id (e.g. "oak_planks"), so replays do not depend on the game's map colours. */
public final class BlockColors {
	private BlockColors() {}

	private static final Map<String, Integer> CACHE = new HashMap<>();

	public static int of(String id) {
		Integer c = CACHE.get(id);
		if (c == null) {
			c = compute(id);
			CACHE.put(id, c);
		}
		return c;
	}

	private static boolean has(String id, String... parts) {
		for (String p : parts) {
			if (id.contains(p)) {
				return true;
			}
		}
		return false;
	}

	static int compute(String id) {
		if (has(id, "grass_block", "moss")) return 0x6A9F3C;
		if (has(id, "leaves", "azalea")) return 0x3E7A2E;
		if (has(id, "snow", "powder")) return 0xF2F5F7;
		if (has(id, "ice")) return 0x9CC4F2;
		if (has(id, "deepslate")) return 0x4A4A50;
		if (has(id, "bedrock")) return 0x2A2A2A;
		if (has(id, "obsidian")) return 0x1B1030;
		if (has(id, "lava", "magma")) return 0xE86A1A;
		if (has(id, "netherrack", "nether_brick", "crimson")) return 0x7A2E2E;
		if (has(id, "warped")) return 0x2E7A7A;
		if (has(id, "end_stone")) return 0xDDDDA0;
		if (has(id, "sand", "sandstone")) return 0xD8CC8E;
		if (has(id, "red_sand", "terracotta", "brick")) return 0xA85A40;
		if (has(id, "gravel", "tuff", "andesite", "cobble", "stone", "diorite", "granite", "calcite", "basalt", "blackstone")) {
			return has(id, "granite") ? 0x9A6A5A : has(id, "diorite") ? 0xB8B8B8 : has(id, "grass") ? 0x6A9F3C : 0x7D7D7D;
		}
		if (has(id, "dirt", "mud", "podzol", "mycelium", "farmland", "path", "root")) return 0x7A5636;
		if (has(id, "log", "wood", "stem", "hyphae")) return 0x6B4F2D;
		if (has(id, "plank", "slab", "stairs", "door", "fence", "chest", "barrel", "crafting", "bookshelf", "table")) return 0x9A7B4A;
		if (has(id, "ore")) return 0x8A8A8A;
		if (has(id, "iron", "copper", "gold", "diamond", "emerald", "lapis", "redstone", "netherite")) return 0xC8C8D0;
		if (has(id, "wool", "carpet", "concrete", "glazed")) return 0xC0C0C8;
		if (has(id, "glass")) return 0xBFE0F0;
		if (has(id, "water")) return 0x3F76E4;
		int h = id.hashCode() * 0x9E3779B1;
		return 0x606060 | ((h >>> 8) & 0x7F7F7F);
	}
}
