package com.cheatclip.replay;

import com.cheatclip.config.CheatConfig;
import com.cheatclip.replay.ReplayData.Ent;
import com.cheatclip.replay.ReplayData.Info;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The only replay class that touches the game: reads the world once per client tick into {@link ReplayRecorder}.
 * Everything is wrapped so that a failure here can never crash the game; it just stops recording.
 */
public final class McCapture {
	private McCapture() {}

	private static ClientLevel lastLevel;
	private static boolean failed;
	private static long tickCount;
	private static final int RANGE = 48;
	private static final int MAX_ENTS = 48;

	public static void onTick(Minecraft mc) {
		CheatConfig cfg = CheatConfig.get();
		ClientLevel lv = mc.level;
		LocalPlayer me = mc.player;
		if (lv == null || me == null || !cfg.recordingNeeded() || !cfg.replayMode() || failed) {
			if (lv == null || me == null || !cfg.replayMode()) {
				ReplayRecorder.clear();
				lastLevel = null;
			}
			return;
		}
		try {
			if (lv != lastLevel) {
				ReplayRecorder.clear();
				lastLevel = lv;
			}
			ReplayRecorder.setCapacitySeconds(cfg.clipSeconds + cfg.postRollSeconds + 4);
			capture(lv, me);
			if ((++tickCount & 1) == 0) {
				ReplayRecorder.scanNext(McCapture::scanColumn, me.getX(), me.getY(), me.getZ());
			}
		} catch (Throwable t) {
			failed = true; // never retry a broken capture every tick
			com.cheatclip.Log.info("Replay recording stopped: " + t);
		}
	}

	private static void capture(ClientLevel lv, LocalPlayer me) {
		var box = me.getBoundingBox().inflate(RANGE);
		List<Entity> found = new ArrayList<>(lv.getEntities((Entity) null, box, e -> e instanceof LivingEntity));
		found.sort(Comparator.comparingDouble((Entity e) -> e == me ? -1 : (e instanceof net.minecraft.client.player.AbstractClientPlayer ? 0 : 1) * 1e6 + e.distanceToSqr(me)));
		if (found.size() > MAX_ENTS) {
			found = found.subList(0, MAX_ENTS);
		}
		List<Ent> out = new ArrayList<>(found.size());
		for (Entity e : found) {
			LivingEntity le = (LivingEntity) e;
			String type = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
			if (type.equals("armor_stand")) {
				continue;
			}
			boolean player = e instanceof net.minecraft.client.player.AbstractClientPlayer;
			ReplayRecorder.info(new Info(e.getId(), e.getName().getString(), player ? "player" : type, e.getBbWidth(), e.getBbHeight()));
			int flags = 0;
			if (e == me) flags |= ReplayData.ME;
			if (e.isShiftKeyDown()) flags |= ReplayData.SNEAK;
			if (e.isSprinting()) flags |= ReplayData.SPRINT;
			if (e.isSwimming()) flags |= ReplayData.SWIM;
			if (le.isFallFlying()) flags |= ReplayData.GLIDE;
			if (le.swinging && le.swingTime == 0) flags |= ReplayData.SWING;
			if (le.hurtTime > 0) flags |= ReplayData.HURT;
			if (le.isBlocking()) flags |= ReplayData.BLOCK;
			if (le.isUsingItem()) flags |= ReplayData.USING;
			if (e.onGround()) flags |= ReplayData.GROUND;
			if (le.getHealth() <= 0f) flags |= ReplayData.DEAD;
			ItemStack held = le.getMainHandItem();
			String item = held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).getPath();
			out.add(new Ent(e.getId(), (float) e.getX(), (float) e.getY(), (float) e.getZ(),
				le.yBodyRot, le.yHeadRot, e.getXRot(), flags, le.getHealth(), item));
		}
		ReplayRecorder.push(out.toArray(new Ent[0]));
	}

	private static boolean scanColumn(int cx, int cz, int minY, int h, byte[] cells, ReplayRecorder.Palette palette) {
		ClientLevel lv = lastLevel;
		if (lv == null || !lv.getChunkSource().hasChunk(cx, cz)) {
			return false;
		}
		LevelChunk chunk = lv.getChunk(cx, cz);
		int worldMin = lv.dimensionType().minY();
		int worldMax = worldMin + lv.dimensionType().height();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int bx = cx << 4, bz = cz << 4;
		for (int yy = 0; yy < h; yy++) {
			int y = minY + yy;
			if (y < worldMin || y >= worldMax) {
				continue;
			}
			for (int lz = 0; lz < 16; lz++) {
				for (int lx = 0; lx < 16; lx++) {
					pos.set(bx + lx, y, bz + lz);
					BlockState s = chunk.getBlockState(pos);
					if (s.isAir()) {
						continue;
					}
					int rgb;
					if (!s.getFluidState().isEmpty()) {
						rgb = 0x3F76E4;
					} else if (!s.getCollisionShape(lv, pos).isEmpty()) {
						rgb = BlockColors.of(BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath());
					} else {
						continue;
					}
					cells[lx + 16 * (lz + 16 * yy)] = (byte) palette.of(rgb);
				}
			}
		}
		return true;
	}

	/** Helper for Engine: reach from an attacker's eyes to a victim's hitbox. */
	public static double reach(Entity attacker, Entity victim) {
		return ReplayData.reach(attacker.getX(), attacker.getY() + attacker.getEyeHeight(), attacker.getZ(),
			victim.getX(), victim.getY(), victim.getZ(), victim.getBbWidth(), victim.getBbHeight());
	}
}
