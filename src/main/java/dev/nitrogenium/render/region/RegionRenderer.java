package dev.nitrogenium.render.region;

import net.minecraft.client.Minecraft;

/**
 * Minecraft 1.21.1: terrain stays vanilla (one vertex buffer and draw per section layer). The region
 * renderer of the newer branches is built on the draw-list API that arrived in 1.21.5. What is left
 * here is the shared entry point for "options changed, rebuild the terrain" and the draw statistics.
 */
public final class RegionRenderer {
	private static volatile boolean reloadRequested;
	private static int draws, lastDraws;

	private RegionRenderer() {
	}

	/** Option changes that affect meshes (leaves, culling) rebuild the terrain, on the render thread. */
	public static void onFrameStart(Minecraft client) {
		if (reloadRequested) {
			reloadRequested = false;
			if (client.levelRenderer != null && client.level != null) client.levelRenderer.allChanged();
		}
	}

	public static void requestReload() {
		reloadRequested = true;
	}

	/** Start of the frame's terrain pass. */
	public static void beginFrame() {
		lastDraws = draws;
		draws = 0;
	}

	public static void countDraws(int n) {
		draws += n;
	}

	public static int lastDrawCalls() {
		return lastDraws;
	}
}
