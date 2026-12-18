package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.post.OwnShadow;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** First-person own shadow: see {@link OwnShadow}. */
@Mixin(WorldRenderer.class)
public abstract class WorldRendererEntitiesMixin {
	@ModifyExpressionValue(method = "fillEntityRenderStates", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/Camera;isThirdPerson()Z"))
	private boolean nitrogenium$includeSelf(boolean thirdPerson) {
		return thirdPerson || OwnShadow.wanted(MinecraftClient.getInstance());
	}

	@WrapOperation(method = "fillEntityRenderStates", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/WorldRenderer;getAndUpdateRenderState(Lnet/minecraft/entity/Entity;F)Lnet/minecraft/client/render/entity/state/EntityRenderState;"))
	private EntityRenderState nitrogenium$liftSelf(WorldRenderer renderer, Entity entity, float tickProgress, Operation<EntityRenderState> original) {
		EntityRenderState state = original.call(renderer, entity, tickProgress);
		MinecraftClient mc = MinecraftClient.getInstance();
		Camera camera = mc.gameRenderer.getCamera();
		if (entity == camera.getFocusedEntity() && !camera.isThirdPerson() && OwnShadow.wanted(mc)) {
			state.y += OwnShadow.OFFSET;
		}
		return state;
	}
}
