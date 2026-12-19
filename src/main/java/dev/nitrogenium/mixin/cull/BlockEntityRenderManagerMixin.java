package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.cull.BlockEntityDistance;
import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderManager;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Block-entity distance test without garbage, then the occlusion result.
 * <p>
 * Vanilla's default {@code isInRenderDistance} builds a {@code Vec3d} for every block entity in
 * every frame (the largest Vec3d allocation site of the render thread in our profile). Renderers
 * that keep the default get the same comparison on primitives; renderers that override it
 * (beacons, mods) are called as before.
 */
@Mixin(BlockEntityRenderManager.class)
public abstract class BlockEntityRenderManagerMixin {
	@WrapOperation(method = "getRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/block/entity/BlockEntityRenderer;isInRenderDistance(Lnet/minecraft/block/entity/BlockEntity;Lnet/minecraft/util/math/Vec3d;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean nitrogenium$distanceAndOcclusion(BlockEntityRenderer renderer, BlockEntity be, Vec3d cameraPos,
			Operation<Boolean> original) {
		boolean inRange = BlockEntityDistance.usesDefaultCheck(renderer)
				? BlockEntityDistance.inRange(be, cameraPos, renderer.getRenderDistance())
				: original.call(renderer, be, cameraPos);
		return OcclusionCuller.filterBlockEntity(be, inRange);
	}
}
