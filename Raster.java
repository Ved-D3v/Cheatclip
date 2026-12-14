package com.cheatclip.replay;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * A tiny software 3D renderer: flat-shaded polygons, a z-buffer, near-plane clipping and distance fog.
 * It exists so replays need nothing from the game's renderer; it runs on its own thread and only produces an int[] image.
 */
public final class Raster {
	public static final float NEAR = 0.08f;

	public final int w, h;
	public final int[] pix;
	private final float[] zbuf; // stores 1/z, larger = closer

	// camera
	public double cx, cy, cz;
	private double fx, fy, fz, rx, rz, ux, uy, uz;
	private double focal;
	private double tanHalfH;
	private int skyTop, skyBottom;
	public double fogStart = 30, fogEnd = 64;

	// scratch
	private final double[] vx = new double[16], vy = new double[16], vz = new double[16];
	private final double[] ox = new double[16], oy = new double[16], oz = new double[16];
	private final float[] sx = new float[16], sy = new float[16], siz = new float[16];

	public Raster(int w, int h) {
		this.w = w;
		this.h = h;
		this.pix = new int[w * h];
		this.zbuf = new float[w * h];
	}

	// ------------------------------------------------------------------ camera / frame

	public void begin(double x, double y, double z, double yawDeg, double pitchDeg, double vfovDeg, int skyTop, int skyBottom) {
		cx = x;
		cy = y;
		cz = z;
		double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
		double s = Math.sin(yaw), c = Math.cos(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
		fx = -s * cp;
		fy = -sp;
		fz = c * cp;
		rx = -c;
		rz = -s;
		ux = -s * sp;
		uy = cp;
		uz = c * sp;
		focal = (h / 2.0) / Math.tan(Math.toRadians(vfovDeg) / 2);
		tanHalfH = (w / 2.0) / focal;
		this.skyTop = skyTop;
		this.skyBottom = skyBottom;
		Arrays.fill(zbuf, 0f);
		for (int j = 0; j < h; j++) {
			int col = lerp(skyTop, skyBottom, j / (double) (h - 1));
			Arrays.fill(pix, j * w, (j + 1) * w, col);
		}
	}

	public int fogColor() {
		return skyBottom;
	}

	/** Project a world point to screen. out = {x, y, depth}. Returns false if behind the camera. */
	public boolean project(double wx, double wy, double wz, double[] out) {
		double dx = wx - cx, dy = wy - cy, dz = wz - cz;
		double zc = dx * fx + dy * fy + dz * fz;
		if (zc < NEAR) {
			return false;
		}
		double xc = dx * rx + dz * rz;
		double yc = dx * ux + dy * uy + dz * uz;
		out[0] = w / 2.0 + xc / zc * focal;
		out[1] = h / 2.0 - yc / zc * focal;
		out[2] = zc;
		return true;
	}

	// ------------------------------------------------------------------ terrain

	/** Visible faces of the coarse block world, built once per clip. */
	public static final class Terrain {
		public int n;
		public int[] x = new int[1024], y = new int[1024], z = new int[1024];
		public byte[] d = new byte[1024];
		public int[] rgb = new int[1024];

		void add(int px, int py, int pz, int dir, int color) {
			if (n == x.length) {
				int m = n * 2;
				x = Arrays.copyOf(x, m);
				y = Arrays.copyOf(y, m);
				z = Arrays.copyOf(z, m);
				d = Arrays.copyOf(d, m);
				rgb = Arrays.copyOf(rgb, m);
			}
			x[n] = px;
			y[n] = py;
			z[n] = pz;
			d[n] = (byte) dir;
			rgb[n] = color;
			n++;
		}
	}

	private static final double[] DIR_SHADE = {0.70, 0.70, 1.0, 0.50, 0.82, 0.82}; // +X -X +Y -Y +Z -Z

	public static Terrain buildTerrain(ReplayData.Clip clip) {
		Map<Long, ReplayData.Column> map = new HashMap<>();
		for (ReplayData.Column c : clip.columns) {
			map.put(key(c.cx(), c.cz()), c);
		}
		Terrain t = new Terrain();
		int[] pal = clip.palette;
		for (ReplayData.Column c : clip.columns) {
			int bx = c.cx() * 16, bz = c.cz() * 16;
			for (int yy = 0; yy < c.h(); yy++) {
				for (int lz = 0; lz < 16; lz++) {
					for (int lx = 0; lx < 16; lx++) {
						int v = c.cells()[lx + 16 * (lz + 16 * yy)] & 0xFF;
						if (v == 0) {
							continue;
						}
						int wx = bx + lx, wy = c.minY() + yy, wz = bz + lz;
						int base = v < pal.length ? pal[v] : 0x808080;
						for (int dir = 0; dir < 6; dir++) {
							int nx = wx + (dir == 0 ? 1 : dir == 1 ? -1 : 0);
							int ny = wy + (dir == 2 ? 1 : dir == 3 ? -1 : 0);
							int nz = wz + (dir == 4 ? 1 : dir == 5 ? -1 : 0);
							if (!occupied(map, nx, ny, nz)) {
								t.add(wx, wy, wz, dir, scale(base, DIR_SHADE[dir]));
							}
						}
					}
				}
			}
		}
		return t;
	}

	/** Unknown columns and anything below a column's bottom count as solid so no faces are made toward them. */
	private static boolean occupied(Map<Long, ReplayData.Column> map, int x, int y, int z) {
		ReplayData.Column c = map.get(key(x >> 4, z >> 4));
		if (c == null) {
			return true;
		}
		int yy = y - c.minY();
		if (yy < 0) {
			return true;
		}
		if (yy >= c.h()) {
			return false;
		}
		return c.cells()[(x & 15) + 16 * ((z & 15) + 16 * yy)] != 0;
	}

	private static long key(int cx, int cz) {
		return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
	}

	private final double[] fv = new double[12];

	public void drawTerrain(Terrain t, double maxDist) {
		double md2 = maxDist * maxDist;
		fogEnd = maxDist;
		fogStart = maxDist * 0.5;
		for (int i = 0; i < t.n; i++) {
			int px = t.x[i], py = t.y[i], pz = t.z[i];
			int dir = t.d[i];
			// back-face test against the face plane
			switch (dir) {
				case 0: if (cx <= px + 1) continue; break;
				case 1: if (cx >= px) continue; break;
				case 2: if (cy <= py + 1) continue; break;
				case 3: if (cy >= py) continue; break;
				case 4: if (cz <= pz + 1) continue; break;
				default: if (cz >= pz) continue; break;
			}
			double mx = px + 0.5 - cx, my = py + 0.5 - cy, mz = pz + 0.5 - cz;
			double dist2 = mx * mx + my * my + mz * mz;
			if (dist2 > md2) {
				continue;
			}
			double zc = mx * fx + my * fy + mz * fz;
			if (zc < -1.5) {
				continue;
			}
			double xc = mx * rx + mz * rz;
			if (Math.abs(xc) > zc * tanHalfH + 1.8) {
				continue;
			}
			double yc = mx * ux + my * uy + mz * uz;
			if (Math.abs(yc) > zc * (h / (double) w) * tanHalfH * 1.0 + 1.8 + (h / (double) w)) {
				continue;
			}
			int color = t.rgb[i];
			double f = fog(Math.sqrt(dist2));
			if (f > 0) {
				color = lerp(color, skyBottom, f);
			}
			double x0 = px, x1 = px + 1, y0 = py, y1 = py + 1, z0 = pz, z1 = pz + 1;
			double[] q = fv;
			switch (dir) {
				case 0: set4(q, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1); break;
				case 1: set4(q, x0, y0, z1, x0, y1, z1, x0, y1, z0, x0, y0, z0); break;
				case 2: set4(q, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0); break;
				case 3: set4(q, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1); break;
				case 4: set4(q, x1, y0, z1, x1, y1, z1, x0, y1, z1, x0, y0, z1); break;
				default: set4(q, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0); break;
			}
			polyWorld(q, 4, color);
		}
	}

	private static void set4(double[] q, double a, double b, double c, double d, double e, double f,
							 double g, double hh, double i, double j, double k, double l) {
		q[0] = a; q[1] = b; q[2] = c; q[3] = d; q[4] = e; q[5] = f;
		q[6] = g; q[7] = hh; q[8] = i; q[9] = j; q[10] = k; q[11] = l;
	}

	private double fog(double dist) {
		if (dist <= fogStart) {
			return 0;
		}
		return Math.min(1.0, (dist - fogStart) / Math.max(1.0, fogEnd - fogStart));
	}

	// ------------------------------------------------------------------ boxes (entities)

	private final double[] bx = new double[12];

	/**
	 * An oriented box. Local axes: lateral (right), up, forward, rotated by yaw and pitch about the box centre.
	 * frontRgb colours the +forward face (the "face" that shows where the thing looks).
	 */
	public void box(double ctrX, double ctrY, double ctrZ, double hx, double hy, double hz,
					double yawDeg, double pitchDeg, int rgb, int frontRgb) {
		double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
		double s = Math.sin(yaw), c = Math.cos(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
		double Fx = -s * cp, Fy = -sp, Fz = c * cp;
		double Rx = -c, Ry = 0, Rz = -s;
		double Ux = -s * sp, Uy = cp, Uz = c * sp;
		// faces: {normal axis sign} -> corner order
		for (int face = 0; face < 6; face++) {
			double nxw, nyw, nzw;
			double[] ca = new double[0];
			int axis = face >> 1;
			double sgn = (face & 1) == 0 ? 1 : -1;
			nxw = (axis == 0 ? Rx : axis == 1 ? Ux : Fx) * sgn;
			nyw = (axis == 0 ? Ry : axis == 1 ? Uy : Fy) * sgn;
			nzw = (axis == 0 ? Rz : axis == 1 ? Uz : Fz) * sgn;
			// back-face cull
			double fxw = ctrX + nxw * (axis == 0 ? hx : axis == 1 ? hy : hz);
			double fyw = ctrY + nyw * (axis == 0 ? hx : axis == 1 ? hy : hz);
			double fzw = ctrZ + nzw * (axis == 0 ? hx : axis == 1 ? hy : hz);
			if (nxw * (cx - fxw) + nyw * (cy - fyw) + nzw * (cz - fzw) <= 0) {
				continue;
			}
			// two in-plane axes
			double a1x, a1y, a1z, a2x, a2y, a2z, e1, e2;
			if (axis == 0) {
				a1x = Ux; a1y = Uy; a1z = Uz; e1 = hy; a2x = Fx; a2y = Fy; a2z = Fz; e2 = hz;
			} else if (axis == 1) {
				a1x = Rx; a1y = Ry; a1z = Rz; e1 = hx; a2x = Fx; a2y = Fy; a2z = Fz; e2 = hz;
			} else {
				a1x = Rx; a1y = Ry; a1z = Rz; e1 = hx; a2x = Ux; a2y = Uy; a2z = Uz; e2 = hy;
			}
			int idx = 0;
			for (int k = 0; k < 4; k++) {
				double u = (k == 0 || k == 3) ? -1 : 1;
				double v = (k < 2) ? -1 : 1;
				bx[idx++] = fxw + a1x * u * e1 + a2x * v * e2;
				bx[idx++] = fyw + a1y * u * e1 + a2y * v * e2;
				bx[idx++] = fzw + a1z * u * e1 + a2z * v * e2;
			}
			double light = 0.55 + 0.45 * Math.max(0, (nxw * 0.3 + nyw * 0.9 + nzw * 0.3) / 1.0);
			int color = (axis == 2 && sgn > 0) ? frontRgb : rgb;
			color = scale(color, Math.min(1.0, light));
			double dist = Math.sqrt(sq(fxw - cx) + sq(fyw - cy) + sq(fzw - cz));
			double f = fog(dist);
			if (f > 0) {
				color = lerp(color, skyBottom, f);
			}
			polyWorld(bx, 4, color);
		}
	}

	private static double sq(double v) {
		return v * v;
	}

	// ------------------------------------------------------------------ polygons

	/** Fill a convex world-space polygon (already back-face tested). */
	private void polyWorld(double[] p, int n, int color) {
		int m = 0;
		// to camera space, then clip to z >= NEAR
		for (int i = 0; i < n; i++) {
			double dx = p[3 * i] - cx, dy = p[3 * i + 1] - cy, dz = p[3 * i + 2] - cz;
			vx[i] = dx * rx + dz * rz;
			vy[i] = dx * ux + dy * uy + dz * uz;
			vz[i] = dx * fx + dy * fy + dz * fz;
		}
		for (int i = 0; i < n; i++) {
			int j = (i + 1) % n;
			boolean inI = vz[i] >= NEAR, inJ = vz[j] >= NEAR;
			if (inI) {
				ox[m] = vx[i]; oy[m] = vy[i]; oz[m] = vz[i];
				m++;
			}
			if (inI != inJ) {
				double t = (NEAR - vz[i]) / (vz[j] - vz[i]);
				ox[m] = vx[i] + (vx[j] - vx[i]) * t;
				oy[m] = vy[i] + (vy[j] - vy[i]) * t;
				oz[m] = NEAR;
				m++;
			}
		}
		if (m < 3) {
			return;
		}
		for (int i = 0; i < m; i++) {
			double iz = 1.0 / oz[i];
			sx[i] = (float) (w / 2.0 + ox[i] * iz * focal);
			sy[i] = (float) (h / 2.0 - oy[i] * iz * focal);
			siz[i] = (float) iz;
		}
		for (int i = 1; i < m - 1; i++) {
			tri(0, i, i + 1, color);
		}
	}

	private void tri(int a, int b, int c, int color) {
		float x0 = sx[a], y0 = sy[a], x1 = sx[b], y1 = sy[b], x2 = sx[c], y2 = sy[c];
		float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
		if (Math.abs(area) < 1e-4f) {
			return;
		}
		int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
		int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
		int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
		int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
		if (minX > maxX || minY > maxY) {
			return;
		}
		float inv = 1f / area;
		float z0 = siz[a], z1 = siz[b], z2 = siz[c];
		int argb = 0xFF000000 | color;
		for (int py = minY; py <= maxY; py++) {
			float fy2 = py + 0.5f;
			int row = py * w;
			for (int px = minX; px <= maxX; px++) {
				float fx2 = px + 0.5f;
				float w0 = ((x1 - fx2) * (y2 - fy2) - (x2 - fx2) * (y1 - fy2)) * inv;
				float w1 = ((x2 - fx2) * (y0 - fy2) - (x0 - fx2) * (y2 - fy2)) * inv;
				float w2 = 1f - w0 - w1;
				if (w0 < -0.001f || w1 < -0.001f || w2 < -0.001f) {
					continue;
				}
				float iz = w0 * z0 + w1 * z1 + w2 * z2;
				int k = row + px;
				if (iz > zbuf[k]) {
					zbuf[k] = iz;
					pix[k] = argb;
				}
			}
		}
	}

	// ------------------------------------------------------------------ lines

	private final double[] pa = new double[3], pb = new double[3];

	/** A 1px line in 3D, drawn on top (no depth test), clipped at the near plane. */
	public void line(double x0, double y0, double z0, double x1, double y1, double z1, int color) {
		double d0 = (x0 - cx) * fx + (y0 - cy) * fy + (z0 - cz) * fz;
		double d1 = (x1 - cx) * fx + (y1 - cy) * fy + (z1 - cz) * fz;
		if (d0 < NEAR && d1 < NEAR) {
			return;
		}
		if (d0 < NEAR) {
			double t = (NEAR - d0) / (d1 - d0);
			x0 += (x1 - x0) * t; y0 += (y1 - y0) * t; z0 += (z1 - z0) * t;
		} else if (d1 < NEAR) {
			double t = (NEAR - d1) / (d0 - d1);
			x1 += (x0 - x1) * t; y1 += (y0 - y1) * t; z1 += (z0 - z1) * t;
		}
		if (!project(x0, y0, z0, pa) || !project(x1, y1, z1, pb)) {
			return;
		}
		int ax = (int) pa[0], ay = (int) pa[1], bx2 = (int) pb[0], by2 = (int) pb[1];
		if (Math.abs(ax) > 4000 || Math.abs(ay) > 4000 || Math.abs(bx2) > 4000 || Math.abs(by2) > 4000) {
			return;
		}
		int dx = Math.abs(bx2 - ax), dy = -Math.abs(by2 - ay);
		int sxs = ax < bx2 ? 1 : -1, sys = ay < by2 ? 1 : -1;
		int err = dx + dy;
		int argb = 0xFF000000 | color;
		for (int guard = 0; guard < 8000; guard++) {
			if (ax >= 0 && ax < w && ay >= 0 && ay < h) {
				pix[ay * w + ax] = argb;
			}
			if (ax == bx2 && ay == by2) {
				break;
			}
			int e2 = 2 * err;
			if (e2 >= dy) {
				err += dy;
				ax += sxs;
			}
			if (e2 <= dx) {
				err += dx;
				ay += sys;
			}
		}
	}

	// ------------------------------------------------------------------ colour helpers

	public static int scale(int rgb, double f) {
		int r = (int) Math.min(255, ((rgb >> 16) & 0xFF) * f);
		int g = (int) Math.min(255, ((rgb >> 8) & 0xFF) * f);
		int b = (int) Math.min(255, (rgb & 0xFF) * f);
		return (r << 16) | (g << 8) | b;
	}

	public static int lerp(int a, int b, double t) {
		int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
		int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
		int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
		return (r << 16) | (g << 8) | bl;
	}
}
