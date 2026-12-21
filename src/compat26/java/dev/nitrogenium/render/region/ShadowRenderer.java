package dev.nitrogenium.render.region;

import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Minecraft 26.1+ stub: built-in shadows draw the region arenas, which do not exist here yet. */
public final class ShadowRenderer {
	private static final Matrix4f IDENTITY = new Matrix4f();

	private ShadowRenderer() {
	}

	public static String failure() {
		return "not available on this Minecraft version yet";
	}

	public static boolean valid() {
		return false;
	}

	public static int texture() {
		return 0;
	}

	public static int entityQuads() {
		return 0;
	}

	public static int drawCalls() {
		return 0;
	}

	public static int originX() {
		return 0;
	}

	public static int originY() {
		return 0;
	}

	public static int originZ() {
		return 0;
	}

	public static Matrix4f matrix() {
		return IDENTITY;
	}

	public static void invalidate() {
	}

	public static void releaseMap() {
	}

	public static boolean render(Minecraft client, Vector3f lightDir, int resolution, float distance, int interval, boolean leaves,
			float[] entityVerts, int entityCount) {
		return false;
	}
}
