package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import net.minecraft.client.render.chunk.ChunkRendererRegionBuilder;
import net.minecraft.client.render.chunk.RenderedChunk;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the section copies made while a region builder creates a snapshot (render thread). */
@Mixin(ChunkRendererRegionBuilder.class)
public abstract class ChunkSnapshotCopyMixin {
	@Inject(method = "getRenderedChunk", at = @At("HEAD"))
	private void nitrogenium$beginSnapshot(World world, int x, int y, int z, CallbackInfoReturnable<RenderedChunk> cir) {
		SnapshotPool.beginSnapshot();
	}

	@Inject(method = "getRenderedChunk", at = @At("RETURN"))
	private void nitrogenium$endSnapshot(World world, int x, int y, int z, CallbackInfoReturnable<RenderedChunk> cir) {
		SnapshotPool.endSnapshot(cir.getReturnValue());
	}
}
