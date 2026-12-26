package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import org.joml.Vector4fc;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;

/**
 * Fewer changes of the picture that is drawn into.
 * <p>
 * The game takes its picture away after every pass and puts it back for the next one, clears the depth of the same
 * picture through a second framebuffer, and shows it through a third. For the driver of a desktop card such a change is
 * one of the dearest there are; the card of a phone, which draws in a small memory of its own, has to write the whole
 * picture out and read it back in every time. Here the picture stays in place until another one is really asked for.
 */
@Mixin(GlCommandEncoder.class)
public abstract class CommandEncoderMixin {
	/** The framebuffer that was drawn into last, and the textures in it. */
	@Unique
	private int nitrogenium$last, nitrogenium$color, nitrogenium$depth;
	/** Whether the picture is shown right from the framebuffer it was drawn into. */
	@Unique
	private boolean nitrogenium$straight;
	/** Whether the driver can be told that something need not be kept; null before it was asked. */
	@Unique
	private Boolean nitrogenium$forgets;

	@WrapWithCondition(method = {"submitRenderPass", "clearColorTexture", "clearDepthTexture",
			"clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V",
			"clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;DIIII)V"},
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glBindFramebuffer(II)V"))
	private boolean nitrogenium$stay(int target, int framebuffer) {
		return framebuffer != 0;
	}

	@Inject(method = "createRenderPass",
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glBindFramebuffer(II)V", shift = At.Shift.AFTER))
	private void nitrogenium$remember(RenderPassDescriptor pass, CallbackInfoReturnable<RenderPassBackend> cir) {
		nitrogenium$last = GlStateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER);
		// only the full size of a texture is what clearing and showing it mean
		List<RenderPassDescriptor.Attachment<Optional<Vector4fc>>> colors = pass.colorAttachments();
		RenderPassDescriptor.Attachment<Optional<Vector4fc>> color = colors.size() == 1 ? colors.getFirst() : null;
		nitrogenium$color = color != null && color.textureView().baseMipLevel() == 0 ? ((GlTexture) color.textureView().texture()).glId() : 0;
		var depth = pass.depthAttachment();
		nitrogenium$depth = depth == null || depth.textureView().baseMipLevel() != 0 ? 0 : ((GlTexture) depth.textureView().texture()).glId();
	}

	@Inject(method = "clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V", at = @At("RETURN"))
	private void nitrogenium$cleared(GpuTexture color, Vector4fc value, GpuTexture depth, double far, CallbackInfo ci) {
		if (color.getMipLevels() != 1) return;
		nitrogenium$last = GlStateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER);
		nitrogenium$color = ((GlTexture) color).glId();
		nitrogenium$depth = ((GlTexture) depth).glId();
	}

	/** Whether the framebuffer drawn into last is still there and in place. */
	@Unique
	private boolean nitrogenium$inPlace() {
		return nitrogenium$last != 0 && GlStateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER) == nitrogenium$last;
	}

	@Inject(method = "clearDepthTexture", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$clearInPlace(GpuTexture depth, double value, CallbackInfo ci) {
		if (depth.isClosed() || ((GlTexture) depth).glId() != nitrogenium$depth || !nitrogenium$inPlace()) return;
		GL11.glClearDepth(value);
		GlStateManager._depthMask(true);
		GlStateManager._disableScissorTest();
		GlStateManager._clear(GL11.GL_DEPTH_BUFFER_BIT);
		ci.cancel();
	}

	@WrapWithCondition(method = "presentTexture", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;bindFrameBufferTextures(IIIII)V"))
	private boolean nitrogenium$show(DirectStateAccess access, int framebuffer, int color, int depth, int level, int target) {
		nitrogenium$straight = color == nitrogenium$color && nitrogenium$inPlace();
		if (nitrogenium$straight && nitrogenium$depth != 0) {
			if (nitrogenium$forgets == null) nitrogenium$forgets = GL.getCapabilities().glInvalidateFramebuffer != 0;
			// nobody asks for the depth of a picture that is finished
			if (nitrogenium$forgets) GL43.glInvalidateFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT);
		}
		return !nitrogenium$straight;
	}

	/** Whatever draws over the finished picture before it is shown finds the window in place, as always. */
	@WrapOperation(method = "presentTexture", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;blitFrameBuffers(IIIIIIIIIIII)V"))
	private void nitrogenium$window(DirectStateAccess access, int from, int to, int a, int b, int c, int d, int e, int f, int g, int h, int mask, int filter, Operation<Void> original) {
		original.call(access, nitrogenium$straight ? nitrogenium$last : from, to, a, b, c, d, e, f, g, h, mask, filter);
		GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
	}
}
