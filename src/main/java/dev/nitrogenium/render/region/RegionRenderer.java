package dev.nitrogenium.render.region;

import net.minecraft.client.Minecraft;

/**
 * Minecraft 26.1+: vanilla packs sections into shared buffers itself, so there is no region renderer here.
 * Nitrogenium narrows vanilla's draw list instead (see TerrainDrawListMixin); this class keeps the reload
 * requests of the options and the numbers for the HUD.
 */
public final class RegionRenderer {
	private static volatile boolean reloadRequested;
	private static int drawCalls, sections;

	private RegionRenderer() {
	}

	public static boolean enabled() {
		return false;
	}

	public static void onWorldLeave() {
		drawCalls = sections = 0;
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

	/** End of the terrain draw list: GL draw calls and section layers in it. */
	public static void countDraws(int calls, int layers) {
		drawCalls = calls;
		sections = layers;
	}

	public static int lastDrawCalls() {
		return drawCalls;
	}

	public static int lastSectionsBatched() {
		return sections;
	}
}
