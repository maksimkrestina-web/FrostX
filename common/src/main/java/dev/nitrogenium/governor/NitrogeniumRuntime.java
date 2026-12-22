package dev.nitrogenium.governor;

/**
 * Live values shared between the governor, the telemetry HUD and the render subsystems.
 * Written on the render thread, volatile so worker threads read a consistent value.
 */
public final class NitrogeniumRuntime {
	/** Scale the 3D world is currently rendered at. Stays 1.0 until the scaler module is active. */
	private static volatile double activeRenderScale = 1.0;
	/** Scale requested by the governor/config; consumed by the scaler module. */
	private static volatile double requestedRenderScale = 1.0;
	private static volatile boolean scalerInstalled;

	private NitrogeniumRuntime() {
	}

	public static double activeRenderScale() {
		return activeRenderScale;
	}

	public static double requestedRenderScale() {
		return requestedRenderScale;
	}

	public static void requestRenderScale(double scale) {
		requestedRenderScale = scale;
		if (!scalerInstalled) {
			activeRenderScale = 1.0;
		}
	}

	/** Called by the resolution scaler once it has applied a scale to the world framebuffer. */
	public static void reportActiveRenderScale(double scale) {
		scalerInstalled = true;
		activeRenderScale = scale;
	}

	public static boolean scalerInstalled() {
		return scalerInstalled;
	}
}
