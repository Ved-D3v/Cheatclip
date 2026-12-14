package net.minecraft.client.gui.components.toasts;
public class ToastManager { public int count; public Toast last; public void addToast(Toast t) { count++; last = t; } }
