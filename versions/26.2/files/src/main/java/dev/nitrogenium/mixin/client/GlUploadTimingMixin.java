package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameSections;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks pictures sent to the GPU: new textures, letters used for the first time, maps. */
@Mixin(targets = {"com.mojang.blaze3d.opengl.GlCommandEncoder", "com.mojang.blaze3d.vulkan.VulkanCommandEncoder"})
public abstract class GlUploadTimingMixin {
	@Inject(method = "writeToTexture*", at = @At("HEAD"), require = 0)
	private void nitrogenium$uploadStart(CallbackInfo ci) {
		FrameSections.enter(FrameSections.TEXTURE);
	}

	@Inject(method = "writeToTexture*", at = @At("RETURN"), require = 0)
	private void nitrogenium$uploadEnd(CallbackInfo ci) {
		FrameSections.leave();
	}
}
