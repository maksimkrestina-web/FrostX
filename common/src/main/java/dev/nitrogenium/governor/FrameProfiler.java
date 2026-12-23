package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

/**
 * Per-frame timing of the phases the governor, the HUD and the benchmark need:
 * <ul>
 * <li>{@code CULL}: section visibility graph update (ChunkRenderingDataPreparer)</li>
 * <li>{@code CHUNKS}: chunk rebuild scheduling + GPU uploads (WorldRenderer#updateChunks)</li>
 * <li>{@code DRAW}: building terrain draw lists (WorldRenderer#renderBlockLayers)</li>
 * </ul>
 * {@link FrameSections} splits the same frame without gaps into entities, sky, interface, buffers and so on.
 * Frames slower than 50 ms (and 2.5x the average) are logged with a breakdown, at most once per
 * second. Render thread only.
 */
public final class FrameProfiler {
	public static final int CULL = 0, CHUNKS = 1, DRAW = 2, TICK = 3, LIGHT = 4, WORLD = 5, SWAP = 6;
	private static final int PHASES = 7;
	private static final String[] NAMES = {"cull", "chunks", "draw", "tick", "light", "world", "swap"};

	private static final long[] start = new long[PHASES];
	private static final long[] accum = new long[PHASES];
	private static final float[] last = new float[PHASES];
	private static final float[] smooth = new float[PHASES];
	private static float lastGc;
	private static long lastLogMs;
	/** Smoothed total frame time, for {@link #swapShare()}. */
	private static float smoothFrame;

	private FrameProfiler() {
	}

	public static void begin(int phase) {
		if (start[phase] == 0L) start[phase] = System.nanoTime();
	}

	public static void end(int phase) {
		long s = start[phase];
		if (s != 0L) {
			accum[phase] += System.nanoTime() - s;
			start[phase] = 0L;
		}
	}

	/** Called once per frame with the previous frame's total time and GC time. */
	static void endFrame(long now, float frameMs, float avgMs, long gcMs) {
		FrameSections.frame(now);
		lastGc = gcMs;
		for (int i = 0; i < PHASES; i++) {
			last[i] = accum[i] / 1_000_000f;
			smooth[i] = smooth[i] * 0.9f + last[i] * 0.1f;
			accum[i] = 0L;
		}
		if (frameMs > 0f && frameMs < 1000f) smoothFrame = smoothFrame * 0.9f + frameMs * 0.1f;
		if (frameMs > 50f && frameMs > avgMs * 2.5f) {
			long time = System.currentTimeMillis();
			if (time - lastLogMs > 1000L) {
				lastLogMs = time;
				Nitrogenium.LOGGER.info("[Nitrogenium] Frame spike {} ms (avg {} ms): gc {} | {} | tick {} (light {}), world {} [cull {}, chunks {}, draw {}], swap {} | {}",
						fmt(frameMs), fmt(avgMs), gcMs, FrameSections.describe(FrameSections.copyLast(), 1f), fmt(last[TICK]), fmt(last[LIGHT]),
						fmt(last[WORLD]), fmt(last[CULL]), fmt(last[CHUNKS]), fmt(last[DRAW]), fmt(last[SWAP]), FrameSections.slowest(3, 5f));
			}
		}
	}

	private static String fmt(float v) {
		return String.valueOf(Math.round(v * 10f) / 10f);
	}

	/** Time of a phase in the last finished frame, ms. */
	public static float last(int phase) {
		return last[phase];
	}

	/** Garbage collection pauses in the last finished frame, ms. */
	public static float lastGc() {
		return lastGc;
	}

	public static float smoothed(int phase) {
		return smooth[phase];
	}

	/**
	 * Fraction of the frame the render thread spends in the buffer swap, where the driver blocks
	 * until the GPU has caught up (or for vsync, which the governor's target already accounts for).
	 * A large share means the GPU, not the CPU, sets the frame rate. 0 when unknown.
	 */
	public static float swapShare() {
		return smoothFrame > 0f ? Math.min(1f, smooth[SWAP] / smoothFrame) : 0f;
	}

	public static String name(int phase) {
		return NAMES[phase];
	}
}
