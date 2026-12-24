package dev.nitrogenium.engine;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

/** What the driver offers of the things the engine can do without, asked once. */
public final class Gpu {
	/** Draw commands that lie in a buffer, each with its own region: one call draws a whole layer. */
	public final boolean indirect;
	/** Buffers that stay mapped while the GPU reads them. */
	public final boolean mapped;

	public Gpu(boolean allowIndirect, boolean allowMapped) {
		GLCapabilities c = GL.getCapabilities();
		indirect = allowIndirect && c.glMultiDrawElementsIndirect != 0L && c.glVertexAttribDivisor != 0L
				&& (c.OpenGL43 || c.GL_ARB_multi_draw_indirect && c.GL_ARB_draw_indirect && c.GL_ARB_base_instance);
		mapped = allowMapped && c.glBufferStorage != 0L && (c.OpenGL44 || c.GL_ARB_buffer_storage);
	}

	@Override
	public String toString() {
		return (indirect ? "indirect" : "direct") + (mapped ? ", mapped" : "");
	}
}
