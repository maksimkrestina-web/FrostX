package dev.nitrogenium.compat;

import org.lwjgl.opengl.GL;

/**
 * Whether the game renders with OpenGL. Minecraft 26.2 added a Vulkan backend (tried first since 26.4);
 * a raw GL call without a context does not throw, it aborts the whole process, so everything that talks
 * to OpenGL directly (built-in shaders, render scale, light overlay, driver detection) asks here first.
 */
public final class GlContext {
	private static volatile boolean available;

	private GlContext() {
	}

	/** Render thread, once the graphics device exists. */
	public static boolean detect() {
		boolean gl;
		try {
			gl = GL.getCapabilities() != null; // throws, without touching native code, when there is no context
		} catch (Throwable t) {
			gl = false;
		}
		available = gl;
		return gl;
	}

	/** False until {@link #detect} found an OpenGL context. */
	public static boolean available() {
		return available;
	}
}
