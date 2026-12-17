package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the client tick (entities, chunk packets, light updates) for the stutter profiler. */
@Mixin(MinecraftClient.class)
public abstract class ClientTickTimingMixin {
	@Inject(method = "tick()V", at = @At("HEAD"), require = 0)
	private void nitrogenium$tickStart(CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.TICK);
	}

	@Inject(method = "tick()V", at = @At("RETURN"), require = 0)
	private void nitrogenium$tickEnd(CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.TICK);
	}
}
