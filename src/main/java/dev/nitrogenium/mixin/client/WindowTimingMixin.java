package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.util.Window;
import net.minecraft.client.util.tracy.TracyFrameCapturer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the buffer swap, where the GL translator waits for the GPU / display. */
@Mixin(Window.class)
public abstract class WindowTimingMixin {
	@Inject(method = "swapBuffers", at = @At("HEAD"), require = 0)
	private void nitrogenium$swapStart(TracyFrameCapturer capturer, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.SWAP);
	}

	@Inject(method = "swapBuffers", at = @At("RETURN"), require = 0)
	private void nitrogenium$swapEnd(TracyFrameCapturer capturer, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.SWAP);
	}
}
