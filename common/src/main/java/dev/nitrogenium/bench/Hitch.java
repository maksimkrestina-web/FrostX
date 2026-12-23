package dev.nitrogenium.bench;

import dev.nitrogenium.governor.FrameSections;
import java.util.Locale;

/** One frame that took far longer than the others, and where its time went (ms). */
public final class Hitch {
	/** What most of the frame was spent on. */
	public enum Cause {
		/** Java's garbage collector stopped the game. */
		MEMORY,
		/** The system stopped the whole game: every thread of it slept, not only the render thread. */
		SYSTEM,
		/** The buffer swap: the GPU, the driver or the screen was not ready. */
		GPU,
		/** Chunk visibility, uploads and draw lists: the part this mod replaces. */
		CHUNKS,
		/** Parts of the frame, see {@link FrameSections.Part}. */
		ENTITIES, BLOCK_ENTITIES, MODELS, PARTICLES, SKY, LIGHT, HAND, HUD, SCREEN,
		/** The client tick. */
		TICK,
		PACKETS, TASKS, TEXTURES, SHADERS, BUFFERS, SOUND,
		/** Nitrogenium's own work. */
		MOD,
		/** The render thread hardly ran: it waited for the driver, or the system gave the core to someone else. */
		WAITING,
		/** World rendering outside of the parts above. */
		WORLD,
		/** The render thread was busy with the rest of the frame. */
		OTHER
	}

	public int run;
	/** Seconds since the start of the measured part of the run. */
	public float at;
	public float ms, gc, swap, chunks, world, tick;
	/** Processor time the render thread really used, or -1 when the system does not tell. */
	public float cpu = -1;
	/** How long every thread of the game stood still, ms (moving benchmark). */
	public float stopped;
	/** Time of every {@link FrameSections.Part}; only until the result is made, then {@link #made} tells it. */
	public transient float[] parts;
	/** The parts, the slowest single steps, and what the render thread was seen doing; or null. */
	public String made, slowest, doing;
	/** The cause by {@link #judge}, or null in results of older versions. */
	private Cause judged;

	/** A frame counts from here on: clearly visible, and far from the usual frame. */
	public static boolean is(float ms, float usual) {
		return ms > 25 && ms > 2.5f * usual;
	}

	/**
	 * Names the cause from the parts of the frame: what took longest beyond its usual time. Every
	 * millisecond belongs to one part, so a frame spent on entities is not called "other".
	 *
	 * @param usual average parts of the run the frame is from
	 */
	void judge(double[] usual) {
		if (parts == null) return;
		made = FrameSections.describe(parts, 1f);
		FrameSections.Part[] all = FrameSections.Part.values();
		double excess = ms, most = 0;
		FrameSections.Part worst = FrameSections.Part.FRAME;
		for (int i = 0; i < parts.length; i++) {
			excess -= usual[i];
			if (parts[i] - usual[i] > most) {
				most = parts[i] - usual[i];
				worst = all[i];
			}
		}
		boolean unnamed = worst == FrameSections.Part.FRAME || worst == FrameSections.Part.WORLD;
		if (gc >= 0.4 * excess) judged = Cause.MEMORY;
		else if (stopped >= 0.5 * excess) judged = Cause.SYSTEM;
		else if (unnamed && cpu >= 0 && cpu < 0.4f * ms) judged = Cause.WAITING;
		else judged = worst == FrameSections.Part.FRAME ? Cause.OTHER : Cause.valueOf(worst.name());
	}

	/** What only the newest results keep: the rest would make the file of results large. */
	void forgetDetails() {
		made = slowest = doing = null;
	}

	public Cause cause() {
		if (judged != null) return judged;
		if (gc >= 0.4f * ms) return Cause.MEMORY;
		if (swap >= 0.5f * ms) return Cause.GPU;
		if (chunks >= 0.4f * ms) return Cause.CHUNKS;
		if (cpu >= 0 && cpu < 0.4f * ms) return Cause.WAITING;
		if (tick >= 0.4f * ms) return Cause.TICK;
		return Cause.OTHER;
	}

	@Override
	public String toString() {
		String s = String.format(Locale.ROOT, "run %d, %.1f s: %.0f ms = %s (gc %.0f, swap %.0f, chunks %.0f, world %.0f, tick %.0f, cpu %s)",
				run + 1, at, ms, cause().name().toLowerCase(Locale.ROOT), gc, swap, chunks, world, tick, cpu < 0 ? "?" : String.format(Locale.ROOT, "%.0f", cpu));
		if (stopped >= 1) s += String.format(Locale.ROOT, ", all threads stopped %.0f", stopped);
		if (made != null) s += " | " + made;
		if (slowest != null && !slowest.isEmpty()) s += " | " + slowest;
		if (doing != null) s += " | in " + doing;
		return s;
	}
}
