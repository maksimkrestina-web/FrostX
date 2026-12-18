package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;

/**
 * Optifine-style zoom. The view narrows smoothly while the key is held (or toggled), the scroll
 * wheel changes the zoom level, and mouse/touch look slows down in proportion so aiming stays
 * precise.
 */
public final class Zoom {
	private static boolean wanted;
	private static double current = 1.0;
	private static double level = Double.NaN;
	private static long lastNanos;

	private Zoom() {
	}

	/** Per frame, render thread. */
	static void update(boolean want) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (Double.isNaN(level)) level = cfg.zoomLevel;
		if (want && !wanted) level = cfg.zoomLevel; // every zoom starts at the configured level
		wanted = want;

		long now = System.nanoTime();
		double dt = lastNanos == 0 ? 0.016 : Math.min(0.1, (now - lastNanos) / 1.0E9);
		lastNanos = now;

		double goal = want ? level : 1.0;
		if (!cfg.zoomSmooth) {
			current = goal;
		} else {
			// exponential approach in log space: zooming in and out feel equally fast
			double k = 1.0 - Math.exp(-dt * 14.0);
			current = Math.exp(Math.log(current) + (Math.log(goal) - Math.log(current)) * k);
			if (Math.abs(current - goal) < 0.002) current = goal;
		}
	}

	public static boolean isZooming() {
		return wanted;
	}

	/** Factor the field of view is divided by (1 = no zoom). */
	public static double factor() {
		return current;
	}

	public static float applyToFov(float fov) {
		return current > 1.0001 ? (float) (fov / current) : fov;
	}

	public static double sensitivityScale() {
		return current > 1.0001 && NitrogeniumConfig.get().zoomReduceSensitivity ? 1.0 / current : 1.0;
	}

	public static boolean hideHand() {
		// only while the zoom is held: the hand is back the moment the key is released
		return wanted && current > 1.01 && NitrogeniumConfig.get().zoomHideHand;
	}

	/** Mouse wheel while zooming; returns true if the scroll was consumed. */
	public static boolean onScroll(double amount) {
		if (!wanted || !NitrogeniumConfig.get().zoomScroll || amount == 0) return false;
		level = Math.max(1.5, Math.min(50.0, level * (amount > 0 ? 1.25 : 0.8)));
		return true;
	}
}
