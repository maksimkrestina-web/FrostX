package dev.nitrogenium.mixin.client;

import com.mojang.blaze3d.opengl.GlFence;
import dev.nitrogenium.governor.FrameSections;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the places in the middle of a frame where the game waits until the GPU has finished with a buffer. */
@Mixin(GlFence.class)
public abstract class GlFenceTimingMixin {
	@Inject(method = "awaitCompletion", at = @At("HEAD"), require = 0)
	private void nitrogenium$waitStart(CallbackInfoReturnable<?> cir) {
		FrameSections.enter(FrameSections.WAIT);
	}

	@Inject(method = "awaitCompletion", at = @At("RETURN"), require = 0)
	private void nitrogenium$waitEnd(CallbackInfoReturnable<?> cir) {
		FrameSections.leave();
	}
}
