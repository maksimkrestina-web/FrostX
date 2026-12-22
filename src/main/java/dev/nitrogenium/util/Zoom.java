package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;

/**
 * Optifine-style zoom. The view narrows smoothly while the key is held (or toggled), the scroll
 * wheel changes the zoom level, and mouse/touch look slows down with it so aiming stays precise.
 * <p>
 * The zoom factor moves towards its goal exponentially in log space (zooming in and out feel
 * equally fast at any frame rate). Mouse sensitivity follows the same animated value and uses the
 * real angle ratio {@code tan(fov/2/zoom) / tan(fov/2)}, so the crosshair moves over the same
 * on-screen distance for the same hand movement at every zoom level.
 */
public final class Zoom {
	private static boolean wanted;
	private static double current = 1.0;
	private static double level = Double.NaN;
	private static long lastNanos;
	private static double configured = Double.NaN;
	/** Field of view before the zoom, from the last {@link #applyToFov} call (degrees). */
	private static float baseFov = 70f;

	private Zoom() {
	}

	/** Per frame, render thread. */
	static void update(boolean want) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (Double.isNaN(level) || cfg.zoomLevel != configured) level = configured = cfg.zoomLevel;
		// every zoom starts at the configured level, or where the wheel left it last time
		if (want && !wanted && !cfg.zoomRemember) level = cfg.zoomLevel;
		wanted = want;

		long now = System.nanoTime();
		double dt = lastNanos == 0 ? 0.016 : Math.min(0.1, (now - lastNanos) / 1.0E9);
		lastNanos = now;

		double goal = want ? level : 1.0;
		if (!cfg.zoomSmooth) {
			current = goal;
		} else {
			double k = 1.0 - Math.exp(-dt * 14.0);
			current = Math.exp(Math.log(current) + (Math.log(goal) - Math.log(current)) * k);
			if (Math.abs(current - goal) < 0.002) current = goal;
		}
	}

	/** Leaving the world: no zoom carried into the next one. */
	public static void reset() {
		wanted = false;
		current = 1.0;
		level = Double.NaN;
		lastNanos = 0;
	}

	public static boolean isZooming() {
		return wanted;
	}

	/** Factor the field of view is divided by (1 = no zoom). */
	public static double factor() {
		return current;
	}

	public static float applyToFov(float fov) {
		if (fov > 1f && fov < 179f) baseFov = fov;
		return current > 1.0001 ? (float) (fov / current) : fov;
	}

	public static double sensitivityScale() {
		if (current <= 1.0001 || !NitrogeniumConfig.get().zoomReduceSensitivity) return 1.0;
		double half = Math.toRadians(baseFov) / 2.0;
		double ratio = Math.tan(half / current) / Math.tan(half);
		return Math.max(0.01, Math.min(1.0, ratio));
	}

	public static boolean hideHand() {
		// only while the zoom is held: the hand is back the moment the key is released
		return wanted && current > 1.01 && NitrogeniumConfig.get().zoomHideHand;
	}

	/** Mouse wheel while zooming; returns true if the scroll was consumed. */
	public static boolean onScroll(double amount) {
		if (!wanted || !NitrogeniumConfig.get().zoomScroll || amount == 0) return false;
		level = Math.max(1.5, Math.min(50.0, level * (amount > 0 ? 1.25 : 0.8)));
		levelText = String.format(java.util.Locale.ROOT, "%.1f\u00d7", level);
		levelShownUntil = System.currentTimeMillis() + 1200;
		return true;
	}

	private static String levelText = "";
	private static long levelShownUntil;

	/** The zoom level for a moment after the wheel changed it, else null. */
	public static String levelText() {
		return wanted && System.currentTimeMillis() < levelShownUntil ? levelText : null;
	}
}
