package dev.nitrogenium.mixin.render.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import dev.nitrogenium.render.post.GlStateCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.21.1's GlStateManager does not remember the bound framebuffers; the state cache needs them. */
@Mixin(value = GlStateManager.class, remap = false)
public abstract class GlStateManagerMixin {
	@Inject(method = "_glBindFramebuffer", at = @At("HEAD"))
	private static void nitrogenium$trackFramebuffer(int target, int framebuffer, CallbackInfo ci) {
		GlStateCache.trackFramebuffer(target, framebuffer);
	}
}
