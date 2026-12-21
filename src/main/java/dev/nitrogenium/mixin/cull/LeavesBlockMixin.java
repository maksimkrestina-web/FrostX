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
 * fast (opaque) leaves included; a forest canopy is mostly such faces. This is the face check every
 * mesher ends in (vanilla's and Fabric's Indigo renderer); {@link LeavesBlockDepthMixin} decides first
 * on vanilla's path and keeps the first inner layer of see-through leaves. Runs on the meshing threads.
 */
@Mixin(Block.class)
public abstract class LeavesBlockMixin {
	@Inject(method = "shouldRenderFace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z",
			at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$cullInnerLeaves(BlockState state, BlockState neighbor, Direction side,
			CallbackInfoReturnable<Boolean> cir) {
		if (state.getBlock() instanceof LeavesBlock && neighbor.getBlock() instanceof LeavesBlock) {
			boolean cull = NitrogeniumConfig.get().leavesCulling;
			dev.nitrogenium.compat.Leaves.count(cull);
			if (cull) cir.setReturnValue(false);
		}
	}
}
