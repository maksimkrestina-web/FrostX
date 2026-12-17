package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderManager;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockEntityRenderManager.class)
public abstract class BlockEntityRenderManagerMixin {
	@Redirect(method = "getRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/block/entity/BlockEntityRenderer;isInRenderDistance(Lnet/minecraft/block/entity/BlockEntity;Lnet/minecraft/util/math/Vec3d;)Z"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private boolean nitrogenium$occlusion(BlockEntityRenderer renderer, BlockEntity be, Vec3d cameraPos) {
		return OcclusionCuller.filterBlockEntity(be, renderer.isInRenderDistance(be, cameraPos));
	}
}
