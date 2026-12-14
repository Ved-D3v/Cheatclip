package net.minecraft.world.phys;
import java.util.Optional;
/** Faithful re-implementation of the parts of AABB the engine uses. */
public class AABB {
	public final double minX, minY, minZ, maxX, maxY, maxZ;
	public AABB(double x1, double y1, double z1, double x2, double y2, double z2) {
		minX = Math.min(x1, x2); minY = Math.min(y1, y2); minZ = Math.min(z1, z2);
		maxX = Math.max(x1, x2); maxY = Math.max(y1, y2); maxZ = Math.max(z1, z2);
	}
	public AABB inflate(double v) { return new AABB(minX - v, minY - v, minZ - v, maxX + v, maxY + v, maxZ + v); }
	public AABB deflate(double v) { return inflate(-v); }
	public boolean contains(Vec3 p) { return p.x >= minX && p.x < maxX && p.y >= minY && p.y < maxY && p.z >= minZ && p.z < maxZ; }
	public double distanceToSqr(Vec3 p) {
		double dx = Math.max(Math.max(minX - p.x, 0.0), p.x - maxX);
		double dy = Math.max(Math.max(minY - p.y, 0.0), p.y - maxY);
		double dz = Math.max(Math.max(minZ - p.z, 0.0), p.z - maxZ);
		return dx * dx + dy * dy + dz * dz;
	}
	public Optional<Vec3> clip(Vec3 from, Vec3 to) {
		double tmin = 0, tmax = 1;
		double[] o = {from.x, from.y, from.z}, d = {to.x - from.x, to.y - from.y, to.z - from.z};
		double[] lo = {minX, minY, minZ}, hi = {maxX, maxY, maxZ};
		for (int i = 0; i < 3; i++) {
			if (Math.abs(d[i]) < 1e-9) { if (o[i] < lo[i] || o[i] > hi[i]) return Optional.empty(); }
			else {
				double t1 = (lo[i] - o[i]) / d[i], t2 = (hi[i] - o[i]) / d[i];
				if (t1 > t2) { double t = t1; t1 = t2; t2 = t; }
				tmin = Math.max(tmin, t1); tmax = Math.min(tmax, t2);
				if (tmin > tmax) return Optional.empty();
			}
		}
		return Optional.of(new Vec3(from.x + d[0] * tmin, from.y + d[1] * tmin, from.z + d[2] * tmin));
	}
}
