package dev.nitrogenium.gametest.mixin;

import dev.nitrogenium.gametest.harness.TestRunner;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts finished frames and client ticks for the test thread. */
@Mixin(Minecraft.class)
public abstract class FrameCounterMixin {
	@Inject(method = "runTick", at = @At("RETURN"))
	private void nitrogeniumTest$frame(boolean tick, CallbackInfo ci) {
		TestRunner.frame();
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void nitrogeniumTest$tick(CallbackInfo ci) {
		TestRunner.tick();
	}
}
