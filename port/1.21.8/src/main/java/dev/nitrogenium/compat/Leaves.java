package dev.nitrogenium.compat;

import net.minecraft.client.Minecraft;

/** 1.21.10: leaves are see-through (cutout) with Fancy or Fabulous graphics; no separate option yet. */
public final class Leaves {
	private Leaves() {
	}

	public static boolean cutout() {
		return Minecraft.useFancyGraphics();
	}
}
