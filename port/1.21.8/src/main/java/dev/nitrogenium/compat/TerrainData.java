package dev.nitrogenium.compat;

import org.joml.Matrix4f;

/** 1.21.10: terrain draws know nothing of the world's coordinates; the region renderer needs the camera to place its regions. */
public final class TerrainData {
	/** Terrain does not use its texture matrix. */
	public static final Matrix4f MATRIX = new Matrix4f();
	/** Exact camera position of this frame's terrain pass. */
	public static double cameraX, cameraY, cameraZ;

	private TerrainData() {
	}
}
