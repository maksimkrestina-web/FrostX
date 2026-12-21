package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.compat.VertexLayout;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Entity shadows: copies entity geometry for the shadow pass while {@link dev.nitrogenium.render.post.EntityCapture}
 * is capturing (between opaque and translucent terrain, render thread only). Chunk material tags are
 * written after meshing instead ({@link dev.nitrogenium.render.terrain.MaterialTagger}), so nothing
 * else runs per vertex.
 */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMaterialMixin {
	@Shadow
	@Final
	private VertexFormat format;
	@Shadow
	@Final
	private com.mojang.renderpearl.api.pipeline.PrimitiveTopology primitiveTopology;

	@ModifyVariable(method = "addVertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int nitrogenium$captureEntity(int color, float x, float y, float z) {
		if (dev.nitrogenium.render.post.EntityCapture.capturing() && (color >>> 24) == 255
				&& VertexLayout.isQuads(primitiveTopology) && VertexLayout.has(format, VertexLayout.Attr.UV1)) {
			// the own player in first person is drawn far above the camera (see OwnShadow)
			float ry = y > dev.nitrogenium.render.post.OwnShadow.OFFSET * 0.5f ? y - dev.nitrogenium.render.post.OwnShadow.OFFSET : y;
			dev.nitrogenium.render.post.EntityCapture.add(x, ry, z);
		}
		return color;
	}
}
