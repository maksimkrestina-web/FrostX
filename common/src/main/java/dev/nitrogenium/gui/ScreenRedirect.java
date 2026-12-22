package dev.nitrogenium.gui;

/**
 * One-shot flag that lets the "Vanilla settings" button open the real VideoOptionsScreen without
 * being redirected back to Nitrogenium. Render thread only.
 */
public final class ScreenRedirect {
	private static boolean bypassNext;

	private ScreenRedirect() {
	}

	public static void bypassNext() {
		bypassNext = true;
	}

	public static boolean consumeBypass() {
		boolean b = bypassNext;
		bypassNext = false;
		return b;
	}
}
