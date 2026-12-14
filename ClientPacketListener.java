package net.minecraft.client.multiplayer;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
public class ClientPacketListener {
	public final Map<UUID, PlayerInfo> infos = new HashMap<>();
	public PlayerInfo getPlayerInfo(UUID id) { return infos.get(id); }
}
