package dev.nitrogenium.mixin.render.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.entity.EntityFrustum;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Entity frustum test without the enlarged copy of the bounding box that vanilla makes for every
 * entity in every frame ({@code getBoundingBox(entity).expand(0.5)}). The margin is applied inside
 * the primitive frustum test instead; the "degenerate box" fallback sees the same average side
 * length as with the enlarged box, so the result is identical.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererFrustumMixin {
	@WrapOperation(method = "shouldRender", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/phys/AABB;inflate(D)Lnet/minecraft/world/phys/AABB;"))
	private AABB nitrogenium$deferExpand(AABB box, double margin, Operation<AABB> original) {
		if (!EntityFrustum.defer(margin)) return original.call(box, margin);
		return box;
	}

	@ModifyExpressionValue(method = "shouldRender", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/phys/AABB;getSize()D"))
	private double nitrogenium$averageWithMargin(double average) {
		return EntityFrustum.averageWithMargin(average);
	}

	@WrapOperation(method = "shouldRender", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/culling/Frustum;isVisible(Lnet/minecraft/world/phys/AABB;)Z", ordinal = 0))
	private boolean nitrogenium$visibleWithMargin(Frustum frustum, AABB box, Operation<Boolean> original) {
		double margin = EntityFrustum.takeMargin();
		if (margin < 0.0) return original.call(frustum, box);
		return EntityFrustum.visible((FrustumInvoker) frustum, box, margin);
	}
}
