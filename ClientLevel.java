package net.minecraft.client.multiplayer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
public class ClientLevel {
	public final Map<Integer, Entity> entities = new HashMap<>();
	public final List<AbstractClientPlayer> players = new ArrayList<>();
	public Entity getEntity(int id) { return entities.get(id); }
	public List<AbstractClientPlayer> players() { return players; }
}
