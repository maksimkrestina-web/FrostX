package dev.nitrogenium.render.region;

import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.MeshData;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/**
 * Minecraft 26.1+ stub. Vanilla now packs sections into one uber buffer and draws them in groups,
 * so the 1.21.x region renderer does not apply; terrain is drawn by vanilla until it is rewritten.
 */
public final class RegionRenderer {
	private static volatile boolean reloadRequested;

	private RegionRenderer() {
	}

	public static boolean enabled() {
		return false;
	}

	public static void prepareOnWorker(ChunkSectionLayer layer, MeshData built, int sectionX, int sectionY, int sectionZ) {
	}

	public static void onWorldLeave() {
	}

	public static void beginFrame() {
	}

	/** Option changes that affect meshes (leaves, culling) still rebuild the terrain, on the render thread. */
	public static void onFrameStart(Minecraft client) {
		if (reloadRequested) {
			reloadRequested = false;
			if (client.levelRenderer != null && client.level != null) client.levelRenderer.allChanged();
		}
	}

	public static void requestReload() {
		reloadRequested = true;
	}

	public static void countVanillaDraws(int n) {
	}

	@SuppressWarnings("rawtypes")
	public static boolean tryHandle(List list, Object element) {
		return false;
	}

	public static void endCollect() {
	}

	public static void setCurrentLayer(Object layer) {
	}

	public static boolean hasDraws() {
		return false;
	}

	public static void drawLayer(RenderPass pass, Collection<String> uniformNames, Object userData) {
	}

	public static int lastDrawCalls() {
		return 0;
	}

	public static int lastSectionsBatched() {
		return 0;
	}

	public static int regionCount() {
		return 0;
	}

	public static int repackCount() {
		return 0;
	}

	public static long arenaBytes() {
		return 0;
	}

	public static long usedBytes() {
		return 0;
	}
}
