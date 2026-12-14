package net.minecraft.world.entity;
import java.util.UUID;
public class Entity {
	public double xo, yo, zo;
	private double x, y, z;
	public int id;
	public UUID uuid = UUID.randomUUID();
	public float bbW = 0.6f, bbH = 1.8f, eyeH = 1.62f, headYaw, xRot;
	public boolean onGround = true, passenger, inWater, inLava;
	public double fallDistance;
	public int getId() { return id; }
	public UUID getUUID() { return uuid; }
	public double getX() { return x; } public double getY() { return y; } public double getZ() { return z; }
	public void setPos(double nx, double ny, double nz) { xo = x; yo = y; zo = z; x = nx; y = ny; z = nz; }
	public void teleportNoOld(double nx, double ny, double nz) { x = xo = nx; y = yo = ny; z = zo = nz; }
	public float getYHeadRot() { return headYaw; }
	public float getXRot() { return xRot; }
	public boolean onGround() { return onGround; }
	public float getBbWidth() { return bbW; }
	public float getBbHeight() { return bbH; }
	public float getEyeHeight() { return eyeH; }
	public boolean isPassenger() { return passenger; }
	public boolean isInWater() { return inWater; }
	public boolean isInLava() { return inLava; }
	public boolean isSpectator() { return false; }
	public double distanceToSqr(Entity o) { double a = x - o.x, b = y - o.y, c = z - o.z; return a * a + b * b + c * c; }
}
