package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.FrameBufferAttachment;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import org.joml.Vector4fc;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL43;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Fewer changes of the picture that is drawn into.
 * <p>
 * The game takes its picture away after every pass and puts it back for the next one, clears its colours and its depth
 * through framebuffers of their own, and shows it through one more. For the driver of a desktop card such a change is
 * one of the dearest there are; the card of a phone, which draws in a small memory of its own, has to write the whole
 * picture out and read it back in every time. Here the picture stays in place until another one is really asked for.
 */
@Mixin(GlCommandEncoder.class)
public abstract class CommandEncoderMixin {
	@Shadow
	@Final
	private GlStateManager stateManager;
	@Shadow
	@Final
	private List<FrameBufferAttachment> renderPassAttachments;

	/** The framebuffer that was drawn into last, and the textures in it. */
	@Unique
	private int nitrogenium$last, nitrogenium$color, nitrogenium$depth;
	/** Whether the picture is shown right from the framebuffer it was drawn into. */
	@Unique
	private boolean nitrogenium$straight;
	/** Whether the driver can be told that something need not be kept; null before it was asked. */
	@Unique
	private Boolean nitrogenium$forgets;

	@WrapWithCondition(method = {"createRenderPass", "submitRenderPass", "clearColorTexture", "clearColorAndDepthTextures", "clearDepthTexture"},
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glBindFramebuffer(II)V"))
	private boolean nitrogenium$stay(GlStateManager state, int target, int framebuffer) {
		return framebuffer != 0;
	}

	/** What the first part of a pass draws into is cleared there, once it is in place. */
	@WrapOperation(method = "createRenderPass", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor$Attachment;clearValue()Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor$Attachment$ClearValue;", ordinal = 0))
	private RenderPassDescriptor.Attachment.ClearValue nitrogenium$later(RenderPassDescriptor.Attachment attachment,
			Operation<RenderPassDescriptor.Attachment.ClearValue> original, RenderPassDescriptor pass) {
		// the list of attachments has just grown by this one
		return nitrogenium$place(pass, renderPassAttachments.size() - 1) != nitrogenium$NOWHERE ? null : original.call(attachment);
	}

	@Unique
	private static final int nitrogenium$NOWHERE = -2, nitrogenium$AS_DEPTH = -1;

	/** As which colour, or as the depth, the first part of a pass uses an attachment. */
	@Unique
	private static int nitrogenium$place(RenderPassDescriptor pass, int attachment) {
		RenderPassLayout.Subpass first = pass.layout().subpass(0);
		if (first.depthStencilAttachment() == attachment) return nitrogenium$AS_DEPTH;
		for (int i = 0; i < first.colorAttachments().size(); i++) if (first.colorAttachments().getByte(i) == attachment) return i;
		return nitrogenium$NOWHERE;
	}

	@Inject(method = "createRenderPass", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
			target = "Lcom/mojang/renderpearl/backend/opengl/GlCommandEncoder;beginSubpass(Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout;I)V"))
	private void nitrogenium$clear(RenderPassDescriptor pass, CallbackInfoReturnable<RenderPassBackend> cir) {
		List<RenderPassDescriptor.Attachment> all = pass.attachments();
		for (int i = 0; i < all.size(); i++) {
			RenderPassDescriptor.Attachment.ClearValue value = all.get(i).clearValue();
			if (value == null) continue;
			int place = nitrogenium$place(pass, i);
			if (place == nitrogenium$NOWHERE) continue;
			if (place != nitrogenium$AS_DEPTH) {
				Vector4fc c = value.color();
				GL33C.glClearBufferfv(GL11.GL_COLOR, place, new float[]{c.x(), c.y(), c.z(), c.w()});
				continue;
			}
			GpuFormat format = all.get(i).textureView().texture().getFormat();
			if (format.hasDepthAspect()) GL33C.glClearBufferfv(GL11.GL_DEPTH, 0, new float[]{value.depth()});
			if (format.hasStencilAspect()) GL33C.glClearBufferiv(GL11.GL_STENCIL, 0, new int[]{value.stencil()});
		}
	}

	@Inject(method = "beginSubpass", at = @At("RETURN"))
	private void nitrogenium$remember(RenderPassLayout layout, int part, CallbackInfo ci) {
		RenderPassLayout.Subpass p = layout.subpass(part);
		nitrogenium$last = stateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER);
		nitrogenium$color = p.colorAttachments().size() == 1 ? nitrogenium$whole(p.colorAttachments().getByte(0)) : 0;
		nitrogenium$depth = nitrogenium$whole(p.depthStencilAttachment());
	}

	/** The texture of an attachment, if it is all of it: only that is what clearing and showing it mean. */
	@Unique
	private int nitrogenium$whole(int attachment) {
		if (attachment < 0) return 0;
		FrameBufferAttachment a = renderPassAttachments.get(attachment);
		return a.fboMipLevel() == 0 ? a.glId() : 0;
	}

	@Inject(method = "clearColorAndDepthTextures", at = @At("RETURN"))
	private void nitrogenium$cleared(GpuTexture color, Vector4fc value, GpuTexture depth, double far, CallbackInfo ci) {
		if (color.getMipLevels() != 1) return;
		nitrogenium$last = stateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER);
		nitrogenium$color = ((GlTexture) color).glId();
		nitrogenium$depth = ((GlTexture) depth).glId();
	}

	/** Whether the framebuffer drawn into last is still there and in place. */
	@Unique
	private boolean nitrogenium$inPlace() {
		return nitrogenium$last != 0 && stateManager.getFrameBuffer(GL30.GL_DRAW_FRAMEBUFFER) == nitrogenium$last;
	}

	@Inject(method = "clearDepthTexture", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$clearInPlace(GpuTexture depth, double value, CallbackInfo ci) {
		if (depth.isClosed() || depth.getMipLevels() != 1 || ((GlTexture) depth).glId() != nitrogenium$depth || !nitrogenium$inPlace()) return;
		GL11.glClearDepth(value);
		stateManager._depthMask(true);
		stateManager._disableScissorTest();
		GlStateManager._clear(GL11.GL_DEPTH_BUFFER_BIT);
		ci.cancel();
	}

	@WrapWithCondition(method = "presentTexture", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;bindFrameBufferTextures(IIIIII)V"))
	private boolean nitrogenium$show(DirectStateAccess access, int framebuffer, int color, int depth, int stencil, int level, int target) {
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
		stateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
	}
}
