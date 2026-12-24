package dev.nitrogenium.gui.hud;

import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.governor.ThermalProbe;

/**
 * Short history for the editor's live graphs: average frame time, the hottest temperature sensor
 * and GC pause time, sampled four times per second into fixed ring buffers (no allocation).
 * {@link #tick()} is called from the HUD every frame and returns at once between samples. About
 * 30 seconds are kept.
 */
public final class HudHistory {
	public static final int SIZE = 120;
	private static final long INTERVAL_NANOS = 250_000_000L;

	public static final float[] FRAME_MS = new float[SIZE];
	public static final float[] TEMP_C = new float[SIZE];
	public static final float[] GC_MS = new float[SIZE];
	private static int head;
	private static int count;
	private static long last;

	private HudHistory() {
	}

	public static void tick() {
		long now = System.nanoTime();
		if (now - last < INTERVAL_NANOS) return;
		last = now;
		PerformanceGovernor gov = PerformanceGovernor.get();
		float temp = Float.NaN;
		temp = max(temp, ThermalProbe.cpuTemperature());
		temp = max(temp, ThermalProbe.gpuTemperature());
		temp = max(temp, ThermalProbe.deviceTemperature());
		FRAME_MS[head] = gov.hudFrameMs();
		TEMP_C[head] = temp;
		// the governor measures GC per 500 ms window; as milliseconds per window
		GC_MS[head] = gov.gcFraction() * 500f;
		head = (head + 1) % SIZE;
		if (count < SIZE) count++;
	}

	private static float max(float a, float b) {
		if (Float.isNaN(b)) return a;
		return Float.isNaN(a) ? b : Math.max(a, b);
	}

	public static int count() {
		return count;
	}

	/** Index of the i-th oldest sample (0 = oldest of {@link #count()}). */
	public static int index(int i) {
		return Math.floorMod(head - count + i, SIZE);
	}

	/** Newest sample of a series, or NaN. */
	public static float latest(float[] series) {
		return count == 0 ? Float.NaN : series[Math.floorMod(head - 1, SIZE)];
	}
}
