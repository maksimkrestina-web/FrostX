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
public abstract class ChunkRenderDataMixin implements dev.nitrogenium.render.region.ArenaMesh {
	@org.spongepowered.asm.mixin.Unique
	private volatile dev.nitrogenium.render.region.ArenaSlice[] nitrogenium$slices;
	@org.spongepowered.asm.mixin.Unique
	private volatile boolean nitrogenium$others;

	@Override
	public dev.nitrogenium.render.region.ArenaSlice[] nitrogenium$arenaSlices() {
		return nitrogenium$slices;
	}

	@Override
	public void nitrogenium$setArenaSlice(int layer, dev.nitrogenium.render.region.ArenaSlice slice) {
		dev.nitrogenium.render.region.ArenaSlice[] a = nitrogenium$slices;
		if (a == null) a = new dev.nitrogenium.render.region.ArenaSlice[3];
		a[layer] = slice;
		nitrogenium$slices = a;
	}

	@Override
	public boolean nitrogenium$hasOtherLayers() {
		return nitrogenium$others;
	}

	@Shadow
	@Final
	private Map<ChunkSectionLayer, SectionBuffers> buffers;

	@Inject(method = "uploadMeshLayer(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lcom/mojang/blaze3d/vertex/MeshData;J)V",
			at = @At("HEAD"), cancellable = true)
	private void nitrogenium$regionUpload(ChunkSectionLayer layer, MeshData built, long sectionPos, CallbackInfo ci) {
		// a rebuilt section: blocks or light changed there, the light overlay rescans it (cheap no-op when off)
		dev.nitrogenium.render.post.LightOverlay.markSectionDirty(sectionPos);
		if (!RegionRenderer.upload(buffers, layer, built, sectionPos)) {
			nitrogenium$others = true;
			return;
		}
		if (buffers.get(layer).getVertexBuffer() instanceof dev.nitrogenium.render.region.ArenaSlice slice) {
			nitrogenium$setArenaSlice(RegionRenderer.arenaIndex(layer), slice);
		}
		ci.cancel();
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
