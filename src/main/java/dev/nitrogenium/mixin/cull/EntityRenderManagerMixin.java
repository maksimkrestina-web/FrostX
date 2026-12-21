package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderManagerMixin {
	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
	private boolean nitrogenium$occlusion(boolean original, Entity entity) {
		return OcclusionCuller.filterEntity(entity, original);
	}
}
