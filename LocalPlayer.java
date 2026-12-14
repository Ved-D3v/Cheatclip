package net.minecraft.client.player;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;
public class LocalPlayer extends AbstractClientPlayer {
	public final List<String> messages = new ArrayList<>();
	public void displayClientMessage(Component c, boolean actionBar) { messages.add(c.getString()); }
}
