package dev.nitrogenium.compat;

import net.minecraft.client.Minecraft;

/** Terrain rebuild after an option that changes meshes. Minecraft 26.2 replaced {@code allChanged}. */
public final class Terrain {
	private Terrain() {
	}

	public static void rebuildAll(Minecraft client) {
		if (client.levelRenderer == null || client.level == null) return;
		client.levelRenderer.invalidateCompiledGeometry(client.level, client.options, client.gameRenderer.mainCamera(), client.getBlockColors());
	}
}
