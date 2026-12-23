package dev.nitrogenium.mixin.client;

import com.mojang.blaze3d.platform.GlStateManager;
import dev.nitrogenium.governor.FrameSections;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the creation of buffers, textures and shaders: the driver may stop the frame for each of them. */
@Mixin(GlStateManager.class)
public abstract class GlCreateTimingMixin {
	@Inject(method = {"_glBufferData(ILjava/nio/ByteBuffer;I)V", "_glBufferData(IJI)V"}, at = @At("HEAD"), require = 0)
	private static void nitrogenium$bufferStart(CallbackInfo ci) {
		FrameSections.enter(FrameSections.BUFFER);
	}

	@Inject(method = {"_glBufferData(ILjava/nio/ByteBuffer;I)V", "_glBufferData(IJI)V"}, at = @At("RETURN"), require = 0)
	private static void nitrogenium$bufferEnd(CallbackInfo ci) {
		FrameSections.leave();
	}

	@Inject(method = {"_texImage2D(IIIIIIIILjava/nio/IntBuffer;)V", "_texSubImage2D(IIIIIIIIJ)V"}, at = @At("HEAD"), require = 0)
	private static void nitrogenium$textureStart(CallbackInfo ci) {
		FrameSections.enter(FrameSections.TEXTURE);
	}

	@Inject(method = {"_texImage2D(IIIIIIIILjava/nio/IntBuffer;)V", "_texSubImage2D(IIIIIIIIJ)V"}, at = @At("RETURN"), require = 0)
	private static void nitrogenium$textureEnd(CallbackInfo ci) {
		FrameSections.leave();
	}

	@Inject(method = {"glCompileShader(I)V", "glLinkProgram(I)V"}, at = @At("HEAD"), require = 0)
	private static void nitrogenium$shaderStart(CallbackInfo ci) {
		FrameSections.enter(FrameSections.SHADER);
	}

	@Inject(method = {"glCompileShader(I)V", "glLinkProgram(I)V"}, at = @At("RETURN"), require = 0)
	private static void nitrogenium$shaderEnd(CallbackInfo ci) {
		FrameSections.leave();
	}
}
