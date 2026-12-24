package dev.nitrogenium.terrain;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/** Handed to the game in place of its own list of sections: wherever it draws a layer of blocks, the engine does. */
final class Sections extends ChunkSectionsToRender {
	Sections(Matrix4fc modelView) {
		super(transform(modelView), 0);
	}

	private static GpuBufferSlice transform(Matrix4fc modelView) {
		var atlas = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
		return RenderSystem.getDynamicUniforms().writeTerrainTransform(modelView, atlas.getWidth(0), atlas.getHeight(0));
	}

	@Override
	protected void render(ChunkSectionLayer layer, RenderPass pass, @Nullable GpuBuffer indices, @Nullable IndexType indexType, boolean improvedFog, boolean cloudsInFog, boolean lines, @Nullable OitStage stage, boolean waterMask) {
		Terrain.draw(layer, pass, layer.pipeline(true, improvedFog, cloudsInFog, lines, stage, waterMask));
	}
}
