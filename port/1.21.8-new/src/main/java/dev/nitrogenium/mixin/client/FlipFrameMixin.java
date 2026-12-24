package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keys and mouse are asked for twice around the swap of the picture. The answers of the first time are not looked at before
 * the second has come, so once, after the swap, gives the same.
 */
@Mixin(RenderSystem.class)
public abstract class FlipFrameMixin {
	@WrapWithCondition(method = "flipFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;pollEvents()V", ordinal = 0), require = 0)
	private static boolean nitrogenium$once() {
		return false;
	}
}
