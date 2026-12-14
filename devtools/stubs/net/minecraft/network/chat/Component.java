package net.minecraft.network.chat;
import net.minecraft.ChatFormatting;
public class Component {
	private final StringBuilder sb = new StringBuilder();
	public static Component literal(String s) { Component c = new Component(); c.sb.append(s); return c; }
	public Component withStyle(ChatFormatting... f) { return this; }
	public Component append(Component o) { sb.append(o.sb); return this; }
	public String getString() { return sb.toString(); }
}
