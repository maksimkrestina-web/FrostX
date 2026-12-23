package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameSections;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the creation of buffers, textures and shaders: the driver may stop the frame for each of them. */
@Mixin(targets = {"com.mojang.blaze3d.opengl.GlDevice", "com.mojang.blaze3d.vulkan.VulkanDevice"})
public abstract class GlCreateTimingMixin {
	@Inject(method = "createBuffer*", at = @At("HEAD"), require = 0)
	private void nitrogenium$bufferStart(CallbackInfoReturnable<?> cir) {
		FrameSections.enter(FrameSections.BUFFER);
	}

	@Inject(method = "createBuffer*", at = @At("RETURN"), require = 0)
	private void nitrogenium$bufferEnd(CallbackInfoReturnable<?> cir) {
		FrameSections.leave();
	}

	@Inject(method = "createTexture*", at = @At("HEAD"), require = 0)
	private void nitrogenium$textureStart(CallbackInfoReturnable<?> cir) {
		FrameSections.enter(FrameSections.TEXTURE);
	}

	@Inject(method = "createTexture*", at = @At("RETURN"), require = 0)
	private void nitrogenium$textureEnd(CallbackInfoReturnable<?> cir) {
		FrameSections.leave();
	}

	@Inject(method = "compilePipeline", at = @At("HEAD"), require = 0)
	private void nitrogenium$shaderStart(CallbackInfoReturnable<?> cir) {
		FrameSections.enter(FrameSections.SHADER);
	}

	@Inject(method = "compilePipeline", at = @At("RETURN"), require = 0)
	private void nitrogenium$shaderEnd(CallbackInfoReturnable<?> cir) {
		FrameSections.leave();
	}
}
