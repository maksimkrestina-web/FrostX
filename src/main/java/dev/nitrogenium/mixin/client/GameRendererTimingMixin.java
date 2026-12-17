package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the whole 3D world pass. */
@Mixin(GameRenderer.class)
public abstract class GameRendererTimingMixin {
	@Inject(method = "renderWorld", at = @At("HEAD"), require = 0)
	private void nitrogenium$worldStart(RenderTickCounter tickCounter, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.WORLD);
	}

	@Inject(method = "renderWorld", at = @At("RETURN"), require = 0)
	private void nitrogenium$worldEnd(RenderTickCounter tickCounter, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.WORLD);
	}
}
