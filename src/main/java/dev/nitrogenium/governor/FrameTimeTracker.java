package dev.nitrogenium.governor;

import java.util.Arrays;

/**
 * Allocation-free ring buffer of frame times. Render thread only.
 */
public final class FrameTimeTracker {
	public static final int CAPACITY = 512;

	private final float[] samples = new float[CAPACITY];
	private final float[] scratch = new float[CAPACITY];
	private int head;
	private int count;
	private long lastFrameNanos;
	private long framesTotal;

	// results of the last compute() call
	private float avgMs;
	private float p99Ms;
	private int computedFrames;

	/** Call once per frame, at the start of the frame. */
	public void onFrameStart(long nowNanos) {
		if (lastFrameNanos != 0L) {
			float ms = (nowNanos - lastFrameNanos) / 1_000_000f;
			// ignore pauses (window hidden, debugger, loading screens) so they don't poison stats
			if (ms > 0f && ms < 1000f) {
				samples[head] = ms;
				head = (head + 1) & (CAPACITY - 1);
				if (count < CAPACITY) count++;
				framesTotal++;
			}
		}
		lastFrameNanos = nowNanos;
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
	 * Computes average and 99th-percentile ("1% low") frame time over the newest frames, using at
	 * most {@code maxFrames} frames and stopping once {@code maxMillis} of frame time is covered.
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
		if (used == 0) {
			avgMs = 0f;
			p99Ms = 0f;
			return;
		}
		avgMs = sum / used;
		Arrays.sort(scratch, 0, used);
		int p = Math.min(used - 1, (int) Math.floor(used * 0.99f));
		p99Ms = scratch[p];
	}

	public float avgMs() {
		return avgMs;
	}

	public float p99Ms() {
		return p99Ms;
	}

	public int computedFrames() {
		return computedFrames;
	}
}
