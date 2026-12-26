package dev.nitrogenium.render.pass;

import org.jspecify.annotations.Nullable;

/** Remembers which picture for the boats' mask is still as its last clearing left it. Render thread only. */
public final class CleanMask {
	private static @Nullable Object clean;

	private CleanMask() {
	}

	/** Whether this picture needs no clearing. If it does, it will be clean afterwards. */
	public static boolean is(Object picture) {
		if (picture == clean) return true;
		clean = picture;
		return false;
	}

	/** A boat is drawn into it. */
	public static void used() {
		clean = null;
	}
}
