package dev.nitrogenium.governor;

import java.util.Arrays;

/**
 * Allocation-free ring buffer of frame times with frame-rate statistics. Render thread only.
 * <p>
 * {@link #compute} looks at the newest frames (a frame count and a time span, whichever ends first)
 * and fills in: average FPS (frames divided by the time they took, i.e. the harmonic mean, the
 * number every benchmark tool reports), median, 95th and 99th percentile frame time (nearest rank),
 * and the "1% low" and "0.1% low": the average frame rate of the slowest 1 % / 0.1 % of those
 * frames (at least one frame each). The capacity holds about a minute at 60 FPS, so the 0.1 % low
 * has enough frames behind it to mean something.
 */
public final class FrameTimeTracker {
	public static final int CAPACITY = 4096;

	private final float[] samples = new float[CAPACITY];
	private final float[] scratch = new float[CAPACITY];
	private int head;
	private int count;
	private long lastFrameNanos;
	private long framesTotal;

	// results of the last compute() call
	private int computedFrames;
	private float sumMs;
	private float avgMs;
	private float p50Ms, p95Ms, p99Ms;
	private float low1Ms, low01Ms;
	private float worstMs;

	/** Call once per frame, at the start of the frame. */
	public void onFrameStart(long nowNanos) {
		if (lastFrameNanos != 0L) {
			float ms = (nowNanos - lastFrameNanos) / 1_000_000f;
			// ignore pauses (window hidden, debugger, loading screens) so they don't poison stats
			if (ms > 0f && ms < 1000f) add(ms);
		}
		lastFrameNanos = nowNanos;
	}

	/** Adds one frame time directly (tests, replays). */
	void add(float ms) {
		samples[head] = ms;
		head = (head + 1) & (CAPACITY - 1);
		if (count < CAPACITY) count++;
		framesTotal++;
	}

	public void reset() {
		head = 0;
		count = 0;
		lastFrameNanos = 0L;
	}

	/**
	 * Copies the newest frame times (oldest first) into {@code out} and returns how many were copied.
	 * Used by the sparkline and the HUD graph; no allocation.
	 */
	public int copyRecent(float[] out) {
		int n = Math.min(out.length, count);
		int idx = (head - n) & (CAPACITY - 1);
		for (int i = 0; i < n; i++) {
			out[i] = samples[idx];
			idx = (idx + 1) & (CAPACITY - 1);
		}
		return n;
	}

	public long framesTotal() {
		return framesTotal;
	}

	/**
	 * Statistics over the newest frames: at most {@code maxFrames} frames, stopping once
	 * {@code maxMillis} of frame time is covered. No allocation (sorts a scratch copy).
	 */
	public void compute(int maxFrames, float maxMillis) {
		int n = Math.min(Math.min(maxFrames, count), CAPACITY);
		float sum = 0f;
		int used = 0;
		int idx = head;
		for (int i = 0; i < n; i++) {
			idx = (idx - 1) & (CAPACITY - 1);
			float v = samples[idx];
			scratch[used++] = v;
			sum += v;
			if (sum >= maxMillis) break;
		}
		computedFrames = used;
		sumMs = sum;
		if (used == 0) {
			avgMs = p50Ms = p95Ms = p99Ms = low1Ms = low01Ms = worstMs = 0f;
			return;
		}
		avgMs = sum / used;
		Arrays.sort(scratch, 0, used);
		p50Ms = rank(used, 0.50);
		p95Ms = rank(used, 0.95);
		p99Ms = rank(used, 0.99);
		worstMs = scratch[used - 1];
		low1Ms = meanOfSlowest(used, 0.01);
		low01Ms = meanOfSlowest(used, 0.001);
	}

	/** Nearest-rank percentile of the sorted scratch: the smallest value with at least p of the frames at or below it. */
	private float rank(int used, double p) {
		int i = (int) Math.ceil(p * used) - 1;
		return scratch[Math.max(0, Math.min(used - 1, i))];
	}

	/** Average of the slowest {@code fraction} of the frames (at least one). */
	private float meanOfSlowest(int used, double fraction) {
		int k = Math.max(1, (int) Math.ceil(used * fraction));
		float s = 0f;
		for (int i = used - k; i < used; i++) s += scratch[i];
		return s / k;
	}

	public float avgMs() {
		return avgMs;
	}

	/** Frames per second over the computed frames (frames / time). */
	public float avgFps() {
		return sumMs > 0f ? computedFrames * 1000f / sumMs : 0f;
	}

	public float medianMs() {
		return p50Ms;
	}

	public float p95Ms() {
		return p95Ms;
	}

	public float p99Ms() {
		return p99Ms;
	}

	/** Frame time of the slowest frame. */
	public float worstMs() {
		return worstMs;
	}

	/** Average frame rate of the slowest 1 % of the frames. */
	public float onePercentLowFps() {
		return low1Ms > 0f ? 1000f / low1Ms : 0f;
	}

	/** Average frame rate of the slowest 0.1 % of the frames. */
	public float pointOnePercentLowFps() {
		return low01Ms > 0f ? 1000f / low01Ms : 0f;
	}

	public int computedFrames() {
		return computedFrames;
	}
}
