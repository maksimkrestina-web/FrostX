package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the whole 3D world pass. */
@Mixin(GameRenderer.class)
public abstract class GameRendererTimingMixin {
	@Inject(method = "renderLevel", at = @At("HEAD"), require = 0)
	private void nitrogenium$worldStart(DeltaTracker tickCounter, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.WORLD);
	}

	@Inject(method = "renderLevel", at = @At("RETURN"), require = 0)
	private void nitrogenium$worldEnd(DeltaTracker tickCounter, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.WORLD);
	}
}
