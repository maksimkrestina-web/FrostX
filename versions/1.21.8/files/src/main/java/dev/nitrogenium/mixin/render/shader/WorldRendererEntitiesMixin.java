package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.light.OwnShadow;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** First-person own shadow: see {@link OwnShadow}. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererEntitiesMixin {
	@ModifyExpressionValue(method = "collectVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z"))
	private boolean nitrogenium$includeSelf(boolean thirdPerson) {
		return thirdPerson || OwnShadow.wanted(Minecraft.getInstance());
	}

	/** 1.21.8 draws entities right away: the own body is lifted by drawing it from a lower camera. */
	@WrapOperation(method = "renderEntities", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"))
	private void nitrogenium$liftSelf(LevelRenderer renderer, Entity entity, double camX, double camY, double camZ, float tickProgress,
			PoseStack matrices, MultiBufferSource buffers, Operation<Void> original) {
		Minecraft mc = Minecraft.getInstance();
		Camera camera = mc.gameRenderer.getMainCamera();
		if (entity == camera.getEntity() && !camera.isDetached() && OwnShadow.wanted(mc)) camY -= OwnShadow.OFFSET;
		original.call(renderer, entity, camX, camY, camZ, tickProgress, matrices, buffers);
	}
}
