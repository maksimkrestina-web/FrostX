package dev.nitrogenium.mixin.render.pass;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.RenderTargetDescriptor;
import com.mojang.renderpearl.api.GpuFormat;
import dev.nitrogenium.render.pass.CleanMask;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boats keep the water out with a picture of their own, as large as the screen. The game clears it in every frame, also
 * when no boat is in sight and nothing was drawn into it: then it still is as the last clearing left it.
 */
@Mixin(RenderTargetDescriptor.class)
public abstract class WaterMaskMixin {
	@Shadow
	@Final
	private RenderTargetDescriptor.@Nullable TextureProperties color, depth;

	@Inject(method = "prepare(Lcom/mojang/blaze3d/pipeline/RenderTarget;)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$stillClean(RenderTarget target, CallbackInfo ci) {
		if (depth != null || color == null || color.format() != GpuFormat.R32_FLOAT || color.clearColor() == null || color.clearColor().x() != -1f) return;
		if (CleanMask.is(target)) ci.cancel();
	}
}
