import com.cheatclip.replay.*;
import com.cheatclip.replay.ReplayData.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;

public class ReplayTest {
	static int p, f;
	static void check(String n, boolean ok, String x) { System.out.println((ok ? "PASS " : "FAIL ") + n + "  " + x); if (ok) p++; else f++; }

	static ReplayRecorder.ColumnScanner world = (cx, cz, minY, h, cells, pal) -> {
		if (Math.abs(cx) > 4 || Math.abs(cz) > 4) return false;
		int stone = pal.of(0x7F7F7F), grass = pal.of(0x7FB238), wood = pal.of(0x8F7748);
		for (int yy = 0; yy < h; yy++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
			int y = minY + yy, wx = cx * 16 + x, wz = cz * 16 + z;
			int v = 0;
			if (y < 60) v = stone; else if (y == 60) v = grass;
			if (wx >= 5 && wx <= 6 && wz >= -3 && wz <= 3 && y > 60 && y <= 63) v = wood; // a little wall
			if (wx == -4 && wz == 4 && y > 60 && y <= 66) v = stone; // pillar
			cells[x + 16 * (z + 16 * yy)] = (byte) v;
		}
		return true;
	};

	static Ent ent(int id, double x, double y, double z, double yaw, double head, double pitch, int flags, String item) {
		return new Ent(id, (float) x, (float) y, (float) z, (float) yaw, (float) head, (float) pitch, flags, 20f, item);
	}

	static ReplayData.Clip record(int ticks) {
		ReplayRecorder.clear();
		ReplayRecorder.setCapacitySeconds(40);
		ReplayRecorder.info(new Info(1, "Me", "player", 0.6f, 1.8f));
		ReplayRecorder.info(new Info(2, "Cheater", "player", 0.6f, 1.8f));
		ReplayRecorder.info(new Info(3, "Bystander", "player", 0.6f, 1.8f));
		ReplayRecorder.info(new Info(4, "zombie", "zombie", 0.6f, 1.95f));
		for (int t = 0; t < ticks; t++) {
			double a = t * 0.05;
			// me stands at (0,61,0) looking at the cheater, who circles me at 3 blocks and keeps the crosshair on me
			double cxp = 3 * Math.sin(a), czp = 3 * Math.cos(a);
			double yawToMe = Math.toDegrees(Math.atan2(-(0 - cxp), 0 - czp));
			int swing = (t % 10 == 0) ? ReplayData.SWING : 0;
			Ent me = ent(1, 0, 61, 0, 0, Math.toDegrees(Math.atan2(-(cxp), czp)), 0, ReplayData.ME | ReplayData.GROUND | ReplayData.SPRINT, "diamond_sword");
			Ent ch = ent(2, cxp, 61, czp, yawToMe, yawToMe, 0, ReplayData.GROUND | swing, t % 20 < 10 ? "mace" : "iron_sword");
			Ent by = ent(3, -6, 61, 5 + Math.sin(a), 90, 90, 10, ReplayData.GROUND | ReplayData.SNEAK, "totem_of_undying");
			Ent z = ent(4, 8, 61, -8, 200, 200, 0, ReplayData.GROUND, "");
			ReplayRecorder.push(new Ent[] {me, ch, by, z});
			if (t % 10 == 0) ReplayRecorder.hit(2, 1, 3.4);
			if (t == 700) ReplayRecorder.event(ReplayData.FLAG, 2, -1, 2f, "Reach: 3.9 blocks");
			if (t == 800) ReplayRecorder.event(ReplayData.POP, 3, -1, 0, "");
			ReplayRecorder.scanNext(world, 0, 61, 0);
		}
		return ReplayRecorder.snapshot(600, "Cheater", "Reach");
	}

	static void png(Raster r, String file) throws Exception {
		BufferedImage bi = new BufferedImage(r.w, r.h, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < r.h; y++) for (int x = 0; x < r.w; x++) bi.setRGB(x, y, r.pix[y * r.w + x] & 0xFFFFFF);
		ImageIO.write(bi, "png", new File(file));
	}

	static int nonSky(Raster r) {
		int n = 0;
		for (int y = 0; y < r.h; y++) {
			int sky = r.pix[y * r.w];
			for (int x = 0; x < r.w; x++) if (r.pix[y * r.w + x] != sky) n++;
		}
		return n;
	}

	public static void main(String[] a) throws Exception {
		String outDir = a.length > 0 ? a[0] : ".";
		Clip clip = record(900);
		check("recorder keeps only the buffer capacity", ReplayRecorder.bufferedTicks() == 40 * 20, "" + ReplayRecorder.bufferedTicks());
		check("snapshot is the requested 600 ticks", clip.frames.size() == 600, "" + clip.frames.size());
		check("terrain columns captured near the players", clip.columns.size() >= 9, "" + clip.columns.size());
		check("palette has the scanned colours", clip.palette.length >= 4, "" + clip.palette.length);
		check("events kept (hits, flag, pop)", clip.events.size() > 20, "" + clip.events.size());
		check("old events fall out of the buffer", clip.events.stream().allMatch(e -> e.tick() >= clip.firstTick), "");
		check("suspect found by name", clip.suspectId() == 2 && clip.meId() == 1, "");

		// round trip
		ByteArrayOutputStream bos = new ByteArrayOutputStream();
		ReplayData.write(bos, clip);
		Clip back = ReplayData.read(new ByteArrayInputStream(bos.toByteArray()));
		boolean same = back.frames.size() == clip.frames.size() && back.events.size() == clip.events.size()
			&& back.columns.size() == clip.columns.size() && back.infos.size() == clip.infos.size() && Arrays.equals(back.palette, clip.palette)
			&& back.frames.get(123).ents()[1].equals(clip.frames.get(123).ents()[1])
			&& Arrays.equals(back.columns.get(2).cells(), clip.columns.get(2).cells());
		check("file round trip is lossless", same, bos.size() + " bytes for " + clip.seconds() + "s");
		check("30 s replay is small (< 500 KB)", bos.size() < 500_000, "" + bos.size());

		ReplayView v = new ReplayView(back);
		check("view starts as the recording player's eyes", v.mode == ReplayView.Mode.POV && v.targetId == 1, "");
		Raster r = new Raster(480, 270);

		v.tick = 100;
		long t0 = System.nanoTime();
		ReplayView.Overlay ov = null;
		for (int i = 0; i < 20; i++) ov = v.draw(r, v.pose());
		double ms = (System.nanoTime() - t0) / 20e6;
		png(r, outDir + "/pov.png");
		check("POV render shows the world", nonSky(r) > 5000, "non-sky px " + nonSky(r));
		check("POV render is fast enough (<40 ms at 480x270)", ms < 40, String.format("%.1f ms/frame, %d faces", ms, v.terrain.n));
		check("name labels produced", ov.labels.stream().anyMatch(l -> l.text().startsWith("Cheater")), ov.labels.size() + " labels");

		v.goTo(ReplayView.Mode.FOLLOW, 2);
		v.tick = 100;
		v.draw(r, v.pose());
		png(r, outDir + "/follow.png");
		check("follow camera renders", nonSky(r) > 5000, "");

		v.goTo(ReplayView.Mode.FREE, 2);
		v.camX = 8; v.camY = 68; v.camZ = 8; v.camYaw = 140; v.camPitch = 30;
		v.update(0.5, 1, 0, 0, false);
		v.draw(r, v.pose());
		png(r, outDir + "/free.png");
		check("free camera moves when asked", Math.abs(v.camX - 8) > 0.5 || Math.abs(v.camZ - 8) > 0.5, String.format("%.2f %.2f", v.camX, v.camZ));

		int flagTick = back.events.stream().filter(e -> e.type() == ReplayData.FLAG).findFirst().get().tick() - back.firstTick;
		v.tick = flagTick + 1; v.mode = ReplayView.Mode.POV; v.targetId = 1;
		ov = v.draw(r, v.pose());
		check("recent events shown as a feed", ov.feed.stream().anyMatch(s -> s.contains("Reach: 3.9")) && ov.feed.stream().anyMatch(s -> s.contains("hit Me")), ov.feed.toString());
		v.seekProgress(1.0);
		check("seeking to the end clamps", v.tick == v.frameCount() - 1, "" + v.tick);
		v.playing = true; v.tick = 590; v.update(2.0, 0, 0, 0, false);
		check("playback stops at the end", !v.playing && v.tick == 599, "");

		// reach helper
		check("reach: 3.0 away centre -> 2.7 to the hitbox", Math.abs(ReplayData.reach(0, 1.62, 0, 3, 0, 0, 0.6, 1.8) - 2.7) < 1e-9, "");
		check("reach: inside the hitbox is 0", ReplayData.reach(0.1, 1, 0, 0, 0, 0, 0.6, 1.8) == 0, "");

		// terrain face building: a lone cube has 6 faces; two touching cubes share no inner faces
		Clip one = new Clip();
		one.palette = new int[] {0, 0xFF0000};
		byte[] cells = new byte[16 * 16 * 4];
		cells[5 + 16 * (5 + 16 * 1)] = 1;
		one.columns.add(new Column(0, 0, 0, 4, cells));
		check("single block -> 6 faces", Raster.buildTerrain(one).n == 6, "" + Raster.buildTerrain(one).n);
		cells[6 + 16 * (5 + 16 * 1)] = 1;
		check("two touching blocks -> 10 faces", Raster.buildTerrain(one).n == 10, "" + Raster.buildTerrain(one).n);

		// empty recorder gives no clip
		ReplayRecorder.clear();
		check("nothing recorded -> no clip", ReplayRecorder.snapshot(100, "x", "y") == null, "");
		System.out.println(p + " passed, " + f + " failed");
		System.exit(f == 0 ? 0 : 1);
	}
}
