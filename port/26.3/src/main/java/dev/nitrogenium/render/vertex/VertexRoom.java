package dev.nitrogenium.render.vertex;

import com.mojang.renderpearl.api.vertex.VertexFormat;

/** A vertex buffer that lends room for many vertices at once instead of taking them number by number. The game's own buffers do. */
public interface VertexRoom {
	/** Whether vertices of this format can be put here now. */
	boolean nitrogenium$takes(VertexFormat format);

	/** Room for {@code n} vertices of this format at the end of the buffer, or 0 if the buffer holds something else. */
	long nitrogenium$room(int n, VertexFormat format);
}
