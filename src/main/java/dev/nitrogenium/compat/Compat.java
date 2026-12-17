package dev.nitrogenium.compat;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Companion mode. Shader packs on Fabric need Iris, and Iris runs on top of Sodium's chunk renderer,
 * so when Sodium is installed Nitrogenium hands world rendering to it and keeps everything else
 * (utilities, panels, governor, entity/particle culling, JVM tuning, memory work).
 */
public final class Compat {
	public static final boolean SODIUM = loaded("sodium");
	public static final boolean IRIS = loaded("iris");

	private Compat() {
	}

	private static boolean loaded(String id) {
		try {
			return FabricLoader.getInstance().isModLoaded(id);
		} catch (Throwable t) {
			return false;
		}
	}

	/** True when Nitrogenium's own terrain renderer is running (no Sodium). */
	public static boolean ownTerrain() {
		return !SODIUM;
	}

	/** Iris owns the world framebuffers; resolution scaling is left to the shader pack. */
	public static boolean renderScaleAllowed() {
		return !IRIS;
	}

	/** Shader pack currently on, if Iris says so. Reflection keeps Iris an optional dependency. */
	public static boolean shadersActive() {
		if (!IRIS) return false;
		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Object inst = api.getMethod("getInstance").invoke(null);
			return (Boolean) api.getMethod("isShaderPackInUse").invoke(inst);
		} catch (Throwable t) {
			return false;
		}
	}
}
