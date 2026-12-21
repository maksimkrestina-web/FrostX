package dev.nitrogenium.compat;

import org.joml.Matrix4f;

/**
 * 1.21.10: the texture matrix terrain draws carry this frame. It holds the camera position (translation
 * column), game time and sun direction (bottom row) for the patched terrain shader; see TerrainShader.
 */
public final class TerrainData {
	public static final Matrix4f MATRIX = new Matrix4f();
	/** Exact camera position of this frame's terrain pass (the matrix holds it only as floats). */
	public static double cameraX, cameraY, cameraZ;

	private TerrainData() {
	}
}
