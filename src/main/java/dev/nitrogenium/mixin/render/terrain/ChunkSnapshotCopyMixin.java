package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the container copies made while the region cache creates a chunk's snapshot (render thread). */
@Mixin(targets = "net.minecraft.client.renderer.chunk.RenderRegionCache$ChunkInfo")
public abstract class ChunkSnapshotCopyMixin {
	@Inject(method = "renderChunk", at = @At("HEAD"))
	private void nitrogenium$beginSnapshot(CallbackInfoReturnable<?> cir) {
		SnapshotPool.beginSnapshot();
	}

	@Inject(method = "renderChunk", at = @At("RETURN"))
	private void nitrogenium$endSnapshot(CallbackInfoReturnable<?> cir) {
		SnapshotPool.endSnapshot(cir.getReturnValue());
	}
}
