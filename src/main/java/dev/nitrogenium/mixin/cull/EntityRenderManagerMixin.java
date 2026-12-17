package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.client.render.entity.EntityRenderManager;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderManager.class)
public abstract class EntityRenderManagerMixin {
	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
	private boolean nitrogenium$occlusion(boolean original, Entity entity) {
		return OcclusionCuller.filterEntity(entity, original);
	}
}
