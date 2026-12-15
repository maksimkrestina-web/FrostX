package dev.frostx.mixin.render.terrain;

import dev.frostx.render.terrain.FaceCulling;
import dev.frostx.render.terrain.FaceRangeHolder;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.chunk.Buffers;
import net.minecraft.client.render.chunk.ChunkRenderData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Links the face ranges of an uploaded layer to the GPU vertex buffer that holds it. */
@Mixin(ChunkRenderData.class)
public abstract class ChunkRenderDataMixin {
	@Inject(method = "upload(Lnet/minecraft/client/render/BlockRenderLayer;Lnet/minecraft/client/render/BuiltBuffer;J)V",
			at = @At("RETURN"))
	private void frostx$linkFaceRanges(BlockRenderLayer layer, BuiltBuffer built, long sectionPos, CallbackInfo ci) {
		Buffers buffers = ((ChunkRenderData) (Object) this).getBuffersForLayer(layer);
		if (buffers != null) {
			FaceCulling.register(buffers.getVertexBuffer(), ((FaceRangeHolder) (Object) built).frostx$getFaceRanges());
		}
	}
}
