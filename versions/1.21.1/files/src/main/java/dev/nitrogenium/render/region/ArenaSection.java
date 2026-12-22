package dev.nitrogenium.render.region;

import com.mojang.blaze3d.vertex.VertexBuffer;

/** Implemented by mixin on the render section: its vertex buffers of the arena layers without a map lookup. */
public interface ArenaSection {
	VertexBuffer nitrogenium$arenaBuffer(int layer);
}
