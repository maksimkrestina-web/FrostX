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

	/** Iris API instance and its {@code isShaderPackInUse()}, looked up once (null: Iris absent or API missing). */
	private static Object irisApi;
	private static java.lang.invoke.MethodHandle irisShadersInUse;
	private static volatile boolean irisResolved;

	/**
	 * Shader pack currently on, if Iris says so. Called several times per frame, so the reflective
	 * lookup happens once and later calls are a plain method-handle invoke (no Class.forName or
	 * getMethod, which allocate on every call).
	 */
	public static boolean shadersActive() {
		if (!IRIS) return false;
		if (!irisResolved) resolveIris();
		java.lang.invoke.MethodHandle h = irisShadersInUse;
		if (h == null) return false;
		try {
			return (boolean) h.invokeExact(irisApi);
		} catch (Throwable t) {
			return false;
		}
	}

	private static synchronized void resolveIris() {
		if (irisResolved) return;
		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Object inst = api.getMethod("getInstance").invoke(null);
			irisShadersInUse = java.lang.invoke.MethodHandles.publicLookup()
					.findVirtual(api, "isShaderPackInUse", java.lang.invoke.MethodType.methodType(boolean.class))
					.asType(java.lang.invoke.MethodType.methodType(boolean.class, Object.class));
			irisApi = inst;
		} catch (Throwable t) {
			irisShadersInUse = null;
			irisApi = null;
		}
		irisResolved = true;
	}
}
