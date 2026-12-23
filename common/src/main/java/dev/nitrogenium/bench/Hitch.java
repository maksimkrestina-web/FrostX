package dev.nitrogenium.bench;

import java.util.Locale;

/** One frame that took far longer than the others, and where its time went (ms). */
public final class Hitch {
	/** What most of the frame was spent on. */
	public enum Cause {
		/** Java's garbage collector stopped the game. */
		MEMORY,
		/** The buffer swap: the GPU, the driver or the screen was not ready. */
		GPU,
		/** Chunk visibility, uploads and draw lists: the part this mod replaces. */
		CHUNKS,
		/** The client tick. */
		TICK,
		/** The render thread hardly ran: it waited for the driver, or the system gave the core to someone else. */
		WAITING,
		/** The render thread was busy with the rest of the frame. */
		OTHER
	}

	public int run;
	/** Seconds since the start of the measured part of the run. */
	public float at;
	public float ms, gc, swap, chunks, world, tick;
	/** Processor time the render thread really used, or -1 when the system does not tell. */
	public float cpu = -1;

	/** A frame counts from here on: clearly visible, and far from the usual frame of this run. */
	public static boolean is(float ms, float usual) {
		return ms > 25 && ms > 2.5f * usual;
	}

	public Cause cause() {
		if (gc >= 0.4f * ms) return Cause.MEMORY;
		if (swap >= 0.5f * ms) return Cause.GPU;
		if (chunks >= 0.4f * ms) return Cause.CHUNKS;
		if (cpu >= 0 && cpu < 0.4f * ms) return Cause.WAITING;
		if (tick >= 0.4f * ms) return Cause.TICK;
		return Cause.OTHER;
	}

	@Override
	public String toString() {
		return String.format(Locale.ROOT, "run %d, %.1f s: %.0f ms = %s (gc %.0f, swap %.0f, chunks %.0f, world %.0f, tick %.0f, cpu %s)",
				run + 1, at, ms, cause().name().toLowerCase(Locale.ROOT), gc, swap, chunks, world, tick, cpu < 0 ? "?" : String.format(Locale.ROOT, "%.0f", cpu));
	}
}
