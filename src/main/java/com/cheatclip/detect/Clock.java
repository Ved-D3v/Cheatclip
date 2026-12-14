package com.cheatclip.detect;

import java.util.function.LongSupplier;

/** Time source for the detector. Real nanoTime in the game; a fake clock in the offline simulations. */
public final class Clock {
	private static LongSupplier source = System::nanoTime;

	private Clock() {
	}

	public static long now() {
		return source.getAsLong();
	}

	/** Used by tests/simulations only. */
	public static void use(LongSupplier s) {
		source = s == null ? System::nanoTime : s;
	}
}
