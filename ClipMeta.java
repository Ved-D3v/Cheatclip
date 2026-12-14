package com.cheatclip.clip;

import java.util.ArrayList;
import java.util.List;

/** Small JSON sidecar saved next to every clip so the menu can describe it. */
public final class ClipMeta {
	public String player = "unknown";
	public String summary = "";
	public List<String> checks = new ArrayList<>();
	public List<String> details = new ArrayList<>();
	public long timeMs;
	public int targetPingMs;
	public int yourPingMs;
	public double tps = 20.0;
	public int frames;
	public double fps;
	public int width;
	public int height;
	public double seconds;
	/** "", "correct" or "false" - set by the user in the viewer; teaches the detector. */
	public String verdict = "";
	/** Where the clip came from: "cheatclip", "autoclip" or "manual". Old clips have none (treated as cheatclip). */
	public String source = "";
	/** "video" (AVI) or "replay" (.ccreplay, free camera). Old clips have none = video. */
	public String type = "";
}
