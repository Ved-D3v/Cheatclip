package com.cheatclip;

import java.util.function.Consumer;

/** Writes to the game log (logs/latest.log). Nothing here ever goes to chat. */
public final class Log {
	/** Replaceable so tests can capture lines. */
	public static Consumer<String> sink = s -> System.out.println("[CheatClip] " + s);

	private Log() {
	}

	public static void info(String line) {
		sink.accept(line);
	}
}
