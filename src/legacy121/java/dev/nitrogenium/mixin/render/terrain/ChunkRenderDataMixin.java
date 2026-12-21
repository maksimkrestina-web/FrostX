package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionBuffers;

/**
 * Opaque and cutout layers go into the region renderer's shared buffers instead of a buffer per
 * section; other layers keep vanilla's upload and get their face ranges linked for culling.
 */
@Mixin(CompiledSectionMesh.class)
public abstract class ChunkRenderDataMixin {
	@Shadow
	@Final
	private Map<ChunkSectionLayer, SectionBuffers> buffers;

	@Inject(method = "uploadMeshLayer(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lcom/mojang/blaze3d/vertex/MeshData;J)V",
			at = @At("HEAD"), cancellable = true)
	private void nitrogenium$regionUpload(ChunkSectionLayer layer, MeshData built, long sectionPos, CallbackInfo ci) {
		// a rebuilt section: blocks or light changed there, the light overlay rescans it (cheap no-op when off)
		dev.nitrogenium.render.post.LightOverlay.markSectionDirty(sectionPos);
		if (RegionRenderer.upload(buffers, layer, built, sectionPos)) ci.cancel();
	}

	@Inject(method = "uploadMeshLayer(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lcom/mojang/blaze3d/vertex/MeshData;J)V",
			at = @At("RETURN"))
	private void nitrogenium$linkFaceRanges(ChunkSectionLayer layer, MeshData built, long sectionPos, CallbackInfo ci) {
		SectionBuffers buffers = ((CompiledSectionMesh) (Object) this).getBuffers(layer);
		if (buffers != null) {
			FaceRangeHolder holder = (FaceRangeHolder) (Object) built;
			FaceCulling.register(buffers.getVertexBuffer(), holder.nitrogenium$getFaceRanges());
			if (buffers.getVertexBuffer() instanceof dev.nitrogenium.render.terrain.FaceRangeCarrier c) {
				c.nitrogenium$setAnimMask(holder.nitrogenium$getAnimMask());
			}
		}
	}
}
