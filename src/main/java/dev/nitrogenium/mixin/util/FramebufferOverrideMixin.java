package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.render.scale.RenderScaler;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hands the reduced-resolution framebuffer to the world renderer while the scaled pass runs. */
@Mixin(GameRenderer.class)
public abstract class FramebufferOverrideMixin {
	@ModifyReturnValue(method = "mainRenderTarget", at = @At("RETURN"))
	private RenderTarget nitrogenium$scaledWorldFramebuffer(RenderTarget original) {
		RenderTarget scaled = RenderScaler.override();
		return scaled != null ? scaled : original;
	}
}
