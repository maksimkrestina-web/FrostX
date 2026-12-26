package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

/**
 * What a frame's time went into: the game tick, the world, the chunks, waiting for the graphics card. For the display, the
 * benchmark and the line in the log after a long frame. Render thread only.
 */
public final class Phases {
	public static final int TICK = 0, WORLD = 1, CHUNKS = 2, DRAW = 3, SWAP = 4;
	private static final int COUNT = 5;

	private static final long[] since = new long[COUNT], sum = new long[COUNT];
	private static final float[] last = new float[COUNT], smooth = new float[COUNT];
	private static long swapped, logged;
	private static float gc, wait;

	private Phases() {
	}

	public static void begin(int phase) {
		if (since[phase] == 0) since[phase] = System.nanoTime();
	}

	public static void end(int phase) {
		if (since[phase] == 0) return;
		long now = System.nanoTime();
		sum[phase] += now - since[phase];
		since[phase] = 0;
		if (phase == SWAP) swapped = now;
	}

	/** The frame has ended. After the swap of the picture there is nothing left to do but to wait for a limit. */
	static void close(long now, float ms, float usual, float pause) {
		wait = sum[SWAP] / 1e6f + (swapped == 0 ? 0 : (now - swapped) / 1e6f);
		swapped = 0;
		gc = pause;
		for (int i = 0; i < COUNT; i++) {
			last[i] = sum[i] / 1e6f;
			smooth[i] += (last[i] - smooth[i]) * 0.1f;
			sum[i] = 0;
		}
		if (ms > 50 && ms > usual * 2.5f && now - logged > 1_000_000_000L) {
			logged = now;
			Nitrogenium.LOGGER.info("[Nitrogenium] Long frame: {} ms (usually {}): tick {}, world {} (chunks {}, drawing them {}), swap {}, garbage collector {}, the rest {}",
					tenths(ms), tenths(usual), tenths(last[TICK]), tenths(last[WORLD]), tenths(last[CHUNKS]), tenths(last[DRAW]), tenths(last[SWAP]), tenths(pause),
					tenths(Math.max(0, ms - last[TICK] - last[WORLD] - last[SWAP] - pause)));
		}
	}

	private static float tenths(float v) {
		return Math.round(v * 10) / 10f;
	}

	/** Milliseconds of a phase in the last frame. */
	public static float last(int phase) {
		return last[phase];
	}

	/** Milliseconds of a phase, evened out over some frames. */
	public static float smooth(int phase) {
		return smooth[phase];
	}

	/** Milliseconds the garbage collector stopped the last frame for. */
	public static float gc() {
		return gc;
	}

	/** Milliseconds the last frame waited for the graphics card, the screen or a limit. */
	static float waited() {
		return wait;
	}
}
