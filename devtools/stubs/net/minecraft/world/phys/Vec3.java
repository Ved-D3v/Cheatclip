package net.minecraft.world.phys;
public class Vec3 {
	public final double x, y, z;
	public Vec3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
	public Vec3 add(double a, double b, double c) { return new Vec3(x + a, y + b, z + c); }
	public Vec3 add(Vec3 o) { return new Vec3(x + o.x, y + o.y, z + o.z); }
	public Vec3 scale(double f) { return new Vec3(x * f, y * f, z * f); }
	public Vec3 subtract(Vec3 o) { return new Vec3(x - o.x, y - o.y, z - o.z); }
	public double dot(Vec3 o) { return x * o.x + y * o.y + z * o.z; }
	public double length() { return Math.sqrt(x * x + y * y + z * z); }
	public double distanceTo(Vec3 o) { return subtract(o).length(); }
}
