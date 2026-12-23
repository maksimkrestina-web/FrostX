package dev.nitrogenium.mixin.client;

import com.mojang.blaze3d.opengl.GlDevice;
import dev.nitrogenium.governor.FrameSections;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Marks the creation of buffers, textures and shaders: the driver may stop the frame for each of them. */
@Mixin(GlDevice.class)
public abstract class GlCreateTimingMixin {
	@Inject(method = {"createBuffer(Ljava/util/function/Supplier;IJ)Lcom/mojang/blaze3d/buffers/GpuBuffer;",
			"createBuffer(Ljava/util/function/Supplier;ILjava/nio/ByteBuffer;)Lcom/mojang/blaze3d/buffers/GpuBuffer;"}, at = @At("HEAD"), require = 0)
	private void nitrogenium$bufferStart(CallbackInfoReturnable<?> cir) {
		FrameSections.enter(FrameSections.BUFFER);
	}

	@Inject(method = {"createBuffer(Ljava/util/function/Supplier;IJ)Lcom/mojang/blaze3d/buffers/GpuBuffer;",
			"createBuffer(Ljava/util/function/Supplier;ILjava/nio/ByteBuffer;)Lcom/mojang/blaze3d/buffers/GpuBuffer;"}, at = @At("RETURN"), require = 0)
	private void nitrogenium$bufferEnd(CallbackInfoReturnable<?> cir) {
		FrameSections.leave();
	}

	@Inject(method = "createTexture(Ljava/lang/String;ILcom/mojang/blaze3d/textures/TextureFormat;IIII)Lcom/mojang/blaze3d/textures/GpuTexture;",
			at = @At("HEAD"), require = 0)
	private void nitrogenium$textureStart(CallbackInfoReturnable<?> cir) {
		FrameSections.enter(FrameSections.TEXTURE);
	}

	@Inject(method = "createTexture(Ljava/lang/String;ILcom/mojang/blaze3d/textures/TextureFormat;IIII)Lcom/mojang/blaze3d/textures/GpuTexture;",
			at = @At("RETURN"), require = 0)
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
