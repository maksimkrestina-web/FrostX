package dev.frostx.mixin.render.terrain;

import dev.frostx.governor.FrameProfiler;
import net.minecraft.client.render.ChunkRenderingDataPreparer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkRenderingDataPreparer.class)
public abstract class ChunkRenderingDataPreparerMixin {
	@Inject(method = "updateSectionOcclusionGraph", at = @At("HEAD"))
	private void frostx$beginCull(CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.CULL);
	}

	@Inject(method = "updateSectionOcclusionGraph", at = @At("RETURN"))
	private void frostx$endCull(CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.CULL);
	}
}
