package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.region.RegionRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Region renderer: its upload queue is emptied right after vanilla's, outside of any render pass. */
@Mixin(SectionRenderDispatcher.class)
public abstract class SectionDispatcherMixin {
	@Inject(method = "uploadGlobalGeomBuffersToGPU", at = @At("RETURN"))
	private void nitrogenium$drainArenas(CallbackInfo ci) {
		RegionRenderer.drain();
	}

	@Inject(method = "dispose", at = @At("HEAD"))
	private void nitrogenium$clearArenaQueue(CallbackInfo ci) {
		RegionRenderer.clearQueue();
	}
}
