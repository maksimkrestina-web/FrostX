package dev.nitrogenium.mixin.client;

import com.mojang.blaze3d.TracyFrameCapture;
import com.mojang.blaze3d.platform.Window;
import dev.nitrogenium.governor.FrameProfiler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the buffer swap, where the GL translator waits for the GPU / display. */
@Mixin(Window.class)
public abstract class WindowTimingMixin {
	@Inject(method = "updateDisplay", at = @At("HEAD"), require = 0)
	private void nitrogenium$swapStart(TracyFrameCapture capturer, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.SWAP);
	}

	@Inject(method = "updateDisplay", at = @At("RETURN"), require = 0)
	private void nitrogenium$swapEnd(TracyFrameCapture capturer, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.SWAP);
	}
}
