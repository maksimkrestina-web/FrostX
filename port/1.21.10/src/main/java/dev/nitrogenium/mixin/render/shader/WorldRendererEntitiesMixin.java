package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.light.OwnShadow;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** First-person own shadow: see {@link OwnShadow}. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererEntitiesMixin {
	@ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z"))
	private boolean nitrogenium$includeSelf(boolean thirdPerson) {
		return thirdPerson || OwnShadow.wanted(Minecraft.getInstance());
	}

	@WrapOperation(method = "extractVisibleEntities", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private EntityRenderState nitrogenium$liftSelf(LevelRenderer renderer, Entity entity, float tickProgress, Operation<EntityRenderState> original) {
		EntityRenderState state = original.call(renderer, entity, tickProgress);
		Minecraft mc = Minecraft.getInstance();
		Camera camera = mc.gameRenderer.getMainCamera();
		if (entity == camera.getEntity() && !camera.isDetached() && OwnShadow.wanted(mc)) {
			state.y += OwnShadow.OFFSET;
		}
		return state;
	}
}
