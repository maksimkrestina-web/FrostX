package dev.nitrogenium.mixin.client;

import com.mojang.blaze3d.opengl.GlCommandEncoder;
import dev.nitrogenium.governor.FrameSections;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks pictures sent to the GPU: new textures, letters used for the first time, maps. */
@Mixin(GlCommandEncoder.class)
public abstract class GlUploadTimingMixin {
	@Inject(method = {
			"writeToTexture(Lcom/mojang/blaze3d/textures/GpuTexture;Lcom/mojang/blaze3d/platform/NativeImage;IIIIIIII)V",
			"writeToTexture(Lcom/mojang/blaze3d/textures/GpuTexture;Ljava/nio/ByteBuffer;Lcom/mojang/blaze3d/platform/NativeImage$Format;IIIIII)V"
	}, at = @At("HEAD"), require = 0)
	private void nitrogenium$uploadStart(CallbackInfo ci) {
		FrameSections.enter(FrameSections.TEXTURE);
	}

	@Inject(method = {
			"writeToTexture(Lcom/mojang/blaze3d/textures/GpuTexture;Lcom/mojang/blaze3d/platform/NativeImage;IIIIIIII)V",
			"writeToTexture(Lcom/mojang/blaze3d/textures/GpuTexture;Ljava/nio/ByteBuffer;Lcom/mojang/blaze3d/platform/NativeImage$Format;IIIIII)V"
	}, at = @At("RETURN"), require = 0)
	private void nitrogenium$uploadEnd(CallbackInfo ci) {
		FrameSections.leave();
	}
}
