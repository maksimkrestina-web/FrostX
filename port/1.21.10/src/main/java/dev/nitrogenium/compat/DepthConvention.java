package dev.nitrogenium.compat;

import org.joml.Matrix4f;

/** The game's depth buffer: 0 at the eye, 1 far away, as OpenGL has it. Newer versions of the game do it another way. */
public final class DepthConvention {
	private DepthConvention() {
	}

	/** The game's projection as the shaders expect it: near plane at -1, far plane at 1. */
	public static Matrix4f classic(Matrix4f projection, Matrix4f dest) {
		return dest.set(projection);
	}
}
