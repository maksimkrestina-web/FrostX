package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.cull.Hidden;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Block entities that are too far away or behind walls are left out. */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityHiddenMixin {
	@WrapOperation(method = "tryExtractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;shouldRender(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/phys/Vec3;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean nitrogenium$near(BlockEntityRenderer renderer, BlockEntity e, Vec3 camera, Operation<Boolean> original) {
		int most = NitrogeniumConfig.get().blockEntityDistance;
		if (most < NitrogeniumConfig.BLOCK_ENTITIES_ALL) {
			BlockPos p = e.getBlockPos();
			double x = p.getX() + 0.5 - camera.x, y = p.getY() + 0.5 - camera.y, z = p.getZ() + 0.5 - camera.z;
			if (x * x + y * y + z * z > most * most) return false;
		}
		return original.call(renderer, e, camera) && !Hidden.hides(e);
	}
}
