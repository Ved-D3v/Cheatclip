package net.minecraft.client.gui.components.toasts;
import net.minecraft.network.chat.Component;
public class SystemToast implements Toast {
	public enum SystemToastId { UNSECURE_SERVER_WARNING, PERIODIC_NOTIFICATION }
	public final Component title, msg;
	public SystemToast(SystemToastId id, Component a, Component b) { title = a; msg = b; }
}
