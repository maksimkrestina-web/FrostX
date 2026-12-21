package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.chunk.Buffers;
import net.minecraft.client.render.chunk.ChunkRenderData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Opaque and cutout layers go into the region renderer's shared buffers instead of a buffer per
 * section; other layers keep vanilla's upload and get their face ranges linked for culling.
 */
@Mixin(ChunkRenderData.class)
public abstract class ChunkRenderDataMixin {
	@Shadow
	@Final
	private Map<BlockRenderLayer, Buffers> buffersByLayer;

	@Inject(method = "upload(Lnet/minecraft/client/render/BlockRenderLayer;Lnet/minecraft/client/render/BuiltBuffer;J)V",
			at = @At("HEAD"), cancellable = true)
	private void nitrogenium$regionUpload(BlockRenderLayer layer, BuiltBuffer built, long sectionPos, CallbackInfo ci) {
		// a rebuilt section: blocks or light changed there, the light overlay rescans it (cheap no-op when off)
		dev.nitrogenium.render.post.LightOverlay.markSectionDirty(sectionPos);
		if (RegionRenderer.upload(buffersByLayer, layer, built, sectionPos)) ci.cancel();
	}

	@Inject(method = "upload(Lnet/minecraft/client/render/BlockRenderLayer;Lnet/minecraft/client/render/BuiltBuffer;J)V",
			at = @At("RETURN"))
	private void nitrogenium$linkFaceRanges(BlockRenderLayer layer, BuiltBuffer built, long sectionPos, CallbackInfo ci) {
		Buffers buffers = ((ChunkRenderData) (Object) this).getBuffersForLayer(layer);
		if (buffers != null) {
			FaceRangeHolder holder = (FaceRangeHolder) (Object) built;
			FaceCulling.register(buffers.getVertexBuffer(), holder.nitrogenium$getFaceRanges());
			if (buffers.getVertexBuffer() instanceof dev.nitrogenium.render.terrain.FaceRangeCarrier c) {
				c.nitrogenium$setAnimMask(holder.nitrogenium$getAnimMask());
			}
		}
	}
}
