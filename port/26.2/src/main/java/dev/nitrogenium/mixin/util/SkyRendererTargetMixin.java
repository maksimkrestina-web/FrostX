package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.render.scale.RenderScaler;
import net.minecraft.client.renderer.SkyRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Render scale. Minecraft 26.2's SkyRenderer keeps the main render target it was created with and
 * draws the sky straight into it, so while the world renders at reduced resolution the sky would land
 * in the real framebuffer and be covered by the stretched world. Point it at the scaled target.
 */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererTargetMixin {
	@ModifyExpressionValue(method = "*", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraft/client/renderer/SkyRenderer;renderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
	private RenderTarget nitrogenium$scaledTarget(RenderTarget original) {
		RenderTarget scaled = RenderScaler.override();
		return scaled != null ? scaled : original;
	}
}
