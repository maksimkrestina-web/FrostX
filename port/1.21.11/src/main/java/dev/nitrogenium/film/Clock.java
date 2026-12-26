package dev.nitrogenium.film;

import net.minecraft.util.Util;

/**
 * The time everything that moves goes by. Usually it is that of the system. While a film is made it stands still until a picture is
 * ready and then goes on by exactly one picture; afterwards it goes on from there, so that nothing ever jumps.
 */
public final class Clock {
	private static long late;
	private static long held;
	private static boolean holds;

	private Clock() {
	}

	public static long nanos() {
		return holds ? held : Util.getNanos() - late;
	}

	public static long millis() {
		return nanos() / 1_000_000L;
	}

	/** Render thread: the clock is moved by hand from now on. */
	static void hold() {
		held = nanos();
		holds = true;
	}

	static void on(long nanos) {
		held += nanos;
	}

	static void release() {
		if (!holds) return;
		holds = false;
		late = Util.getNanos() - held;
	}
}
