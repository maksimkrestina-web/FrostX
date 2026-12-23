package dev.nitrogenium.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

/**
 * Since 26.2 the game's depth buffer runs backwards (1 = near plane, 0 = far) and, where the driver has
 * ARB_clip_control, clip space depth goes from 0 to 1 instead of -1 to 1. The built-in shaders keep working
 * with the classic values: they read {@code 1.0 - depth}, and the projection matrix gets the matching z row.
 */
public final class DepthConvention {
	/** Depth function that keeps what is nearer or equally far. */
	public static final int NEARER_OR_EQUAL = GL11.GL_GEQUAL;

	private DepthConvention() {
	}

	public static boolean zeroToOne() {
		return RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
	}

	/** Vanilla's projection as the shaders expect it: near plane at -1, far plane at 1. */
	public static Matrix4f classic(Matrix4f projection, Matrix4f dest) {
		dest.set(projection);
		// classic depth is 1 - depth: z' = w - 2z for a 0..1 clip space, z' = -z for -1..1
		if (zeroToOne()) {
			dest.m02(projection.m03() - 2f * projection.m02());
			dest.m12(projection.m13() - 2f * projection.m12());
			dest.m22(projection.m23() - 2f * projection.m22());
			dest.m32(projection.m33() - 2f * projection.m32());
		} else {
			dest.m02(-projection.m02());
			dest.m12(-projection.m12());
			dest.m22(-projection.m22());
			dest.m32(-projection.m32());
		}
		return dest;
	}
}
