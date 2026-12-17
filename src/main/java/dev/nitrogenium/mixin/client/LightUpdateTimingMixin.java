package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.chunk.light.LightingProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Times light propagation done on the render thread (the integrated server's own calls are ignored). */
@Mixin(LightingProvider.class)
public abstract class LightUpdateTimingMixin {
	@Inject(method = "doLightUpdates", at = @At("HEAD"), require = 0)
	private void nitrogenium$lightStart(CallbackInfoReturnable<Integer> cir) {
		if (MinecraftClient.getInstance().isOnThread()) FrameProfiler.begin(FrameProfiler.LIGHT);
	}

	@Inject(method = "doLightUpdates", at = @At("RETURN"), require = 0)
	private void nitrogenium$lightEnd(CallbackInfoReturnable<Integer> cir) {
		if (MinecraftClient.getInstance().isOnThread()) FrameProfiler.end(FrameProfiler.LIGHT);
	}
}
