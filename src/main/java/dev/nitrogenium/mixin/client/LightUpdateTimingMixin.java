package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Times light propagation done on the render thread (the integrated server's own calls are ignored). */
@Mixin(LevelLightEngine.class)
public abstract class LightUpdateTimingMixin {
	@Inject(method = "runLightUpdates", at = @At("HEAD"), require = 0)
	private void nitrogenium$lightStart(CallbackInfoReturnable<Integer> cir) {
		if (Minecraft.getInstance().isSameThread()) FrameProfiler.begin(FrameProfiler.LIGHT);
	}

	@Inject(method = "runLightUpdates", at = @At("RETURN"), require = 0)
	private void nitrogenium$lightEnd(CallbackInfoReturnable<Integer> cir) {
		if (Minecraft.getInstance().isSameThread()) FrameProfiler.end(FrameProfiler.LIGHT);
	}
}
