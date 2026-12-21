package dev.nitrogenium.compat;

import net.minecraft.client.Minecraft;

/** Terrain rebuild after an option that changes meshes. Minecraft 26.2 moved {@code allChanged} to {@code LevelExtractor}. */
public final class Terrain {
	private Terrain() {
	}

	public static void rebuildAll(Minecraft client) {
		if (client.levelExtractor == null || client.level == null) return;
		client.levelExtractor.allChanged();
	}
}
