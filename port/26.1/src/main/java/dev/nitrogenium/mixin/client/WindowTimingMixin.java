package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.TracyFrameCapture;
import dev.nitrogenium.governor.FrameProfiler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Swap timing: Minecraft 26.1 presents the frame with {@code RenderSystem.flipFrame} in {@code renderFrame}. */
@Mixin(Minecraft.class)
public abstract class WindowTimingMixin {
	@WrapOperation(method = "renderFrame", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderSystem;flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V"), require = 0)
	private void nitrogenium$swap(TracyFrameCapture capture, Operation<Void> original) {
		FrameProfiler.begin(FrameProfiler.SWAP);
		try {
			original.call(capture);
		} finally {
			FrameProfiler.end(FrameProfiler.SWAP);
		}
	}
}
