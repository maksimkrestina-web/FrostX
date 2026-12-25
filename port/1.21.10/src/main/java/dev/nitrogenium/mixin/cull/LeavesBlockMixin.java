package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaves culling: faces between two leaf blocks are not meshed. 1.21.10 keeps every inner leaf face,
 * fast (opaque) leaves included; a forest canopy is mostly such faces (the mod's own
 * mesher has the same rule). Runs on the meshing threads.
 */
@Mixin(Block.class)
public abstract class LeavesBlockMixin {
	@Inject(method = "shouldRenderFace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z",
			at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$cullInnerLeaves(BlockState state, BlockState neighbor, Direction side,
			CallbackInfoReturnable<Boolean> cir) {
		if (state.getBlock() instanceof LeavesBlock && neighbor.getBlock() instanceof LeavesBlock) {
			if (NitrogeniumConfig.get().leavesCulling) cir.setReturnValue(false);
		}
	}
}
