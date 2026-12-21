package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the section copies made while a region builder creates a snapshot (render thread). */
@Mixin(RenderRegionCache.class)
public abstract class ChunkSnapshotCopyMixin {
	@Inject(method = "getSectionDataCopy", at = @At("HEAD"))
	private void nitrogenium$beginSnapshot(Level world, int x, int y, int z, CallbackInfoReturnable<SectionCopy> cir) {
		SnapshotPool.beginSnapshot();
	}

	@Inject(method = "getSectionDataCopy", at = @At("RETURN"))
	private void nitrogenium$endSnapshot(Level world, int x, int y, int z, CallbackInfoReturnable<SectionCopy> cir) {
		SnapshotPool.endSnapshot(cir.getReturnValue());
	}
}
