package net.minecraft.client;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
public class Minecraft {
	private static final Minecraft I = new Minecraft();
	public ClientLevel level;
	public LocalPlayer player;
	public ClientPacketListener connection;
	public final net.minecraft.client.gui.components.toasts.ToastManager toasts = new net.minecraft.client.gui.components.toasts.ToastManager();
	public static Minecraft getInstance() { return I; }
	public ClientPacketListener getConnection() { return connection; }
	public net.minecraft.client.gui.components.toasts.ToastManager getToastManager() { return toasts; }
	public void execute(Runnable r) { r.run(); }
	public boolean isSameThread() { return true; }
}
