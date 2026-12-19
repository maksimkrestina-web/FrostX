package dev.nitrogenium.mixin.render.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.entity.EntityFrustum;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.util.math.Box;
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
			target = "Lnet/minecraft/util/math/Box;expand(D)Lnet/minecraft/util/math/Box;"))
	private Box nitrogenium$deferExpand(Box box, double margin, Operation<Box> original) {
		if (!EntityFrustum.defer(margin)) return original.call(box, margin);
		return box;
	}

	@ModifyExpressionValue(method = "shouldRender", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/util/math/Box;getAverageSideLength()D"))
	private double nitrogenium$averageWithMargin(double average) {
		return EntityFrustum.averageWithMargin(average);
	}

	@WrapOperation(method = "shouldRender", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/Frustum;isVisible(Lnet/minecraft/util/math/Box;)Z", ordinal = 0))
	private boolean nitrogenium$visibleWithMargin(Frustum frustum, Box box, Operation<Boolean> original) {
		double margin = EntityFrustum.takeMargin();
		if (margin < 0.0) return original.call(frustum, box);
		return EntityFrustum.visible((FrustumInvoker) frustum, box, margin);
	}
}
