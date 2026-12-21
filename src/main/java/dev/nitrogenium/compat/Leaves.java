package dev.nitrogenium.compat;

import net.minecraft.client.Minecraft;

/** 1.21.10: leaves are see-through (cutout) with Fancy or Fabulous graphics; no separate option yet. */
public final class Leaves {
	private Leaves() {
	}

	private static final java.util.concurrent.atomic.AtomicLong CHECKS = new java.util.concurrent.atomic.AtomicLong();
	private static final java.util.concurrent.atomic.AtomicLong CULLED = new java.util.concurrent.atomic.AtomicLong();

	/** Leaf-against-leaf face checks seen and faces dropped (diagnostics for the game test). */
	public static void count(boolean culled) {
		CHECKS.incrementAndGet();
		if (culled) CULLED.incrementAndGet();
	}

	public static String stats() {
		return CHECKS.get() + " checks, " + CULLED.get() + " culled";
	}

	public static boolean cutout() {
		return Minecraft.useFancyGraphics();
	}
}
