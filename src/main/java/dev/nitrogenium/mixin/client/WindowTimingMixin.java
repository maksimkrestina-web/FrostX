package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.frontend.FrontendGpuSurface;
import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Swap timing: Minecraft 26.2 presents the frame with {@code GpuSurface.present} in {@code renderFrame}. */
@Mixin(Minecraft.class)
public abstract class WindowTimingMixin {
	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/frontend/FrontendGpuSurface;present()V"), require = 0)
	private void nitrogenium$swap(GpuSurface surface, Operation<Void> original) {
		FrameProfiler.begin(FrameProfiler.SWAP);
		try {
			original.call(surface);
		} finally {
			FrameProfiler.end(FrameProfiler.SWAP);
		}
	}
}
