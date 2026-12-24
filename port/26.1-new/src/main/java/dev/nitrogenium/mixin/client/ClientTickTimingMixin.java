package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.Phases;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the client tick (entities, chunk packets, light updates) for the stutter profiler. */
@Mixin(Minecraft.class)
public abstract class ClientTickTimingMixin {
	@Inject(method = "tick()V", at = @At("HEAD"), require = 0)
	private void nitrogenium$tickStart(CallbackInfo ci) {
		Phases.begin(Phases.TICK);
	}

	@Inject(method = "tick()V", at = @At("RETURN"), require = 0)
	private void nitrogenium$tickEnd(CallbackInfo ci) {
		Phases.end(Phases.TICK);
	}
}
