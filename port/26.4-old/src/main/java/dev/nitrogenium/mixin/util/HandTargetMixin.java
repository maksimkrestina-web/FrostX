package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.render.scale.RenderScaler;
import net.minecraft.client.renderer.GameRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The hand and what covers the eyes (fire, a block, a pumpkin) belong to the picture of the world: they are drawn into
 * its target too. The game takes the target from the field here, past {@link FramebufferOverrideMixin}.
 */
@Mixin(GameRenderer.class)
public abstract class HandTargetMixin {
	@ModifyExpressionValue(method = {"render3dHud", "renderItemInHand"}, at = {
			@At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"),
			@At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/renderer/GameRenderer;hud3DTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;")})
	private RenderTarget nitrogenium$sameTarget(RenderTarget original) {
		RenderTarget world = RenderScaler.override();
		return world != null ? world : original;
	}
}
