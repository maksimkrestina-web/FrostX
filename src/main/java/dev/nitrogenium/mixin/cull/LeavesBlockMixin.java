package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.compat.Leaves;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaves culling, in the face check every mesher ends in (vanilla's and Fabric's Indigo renderer).
 * Fast (opaque) leaves: every face between two leaf blocks is dropped. Fancy leaves, with depth: such
 * a face stays only if what lies behind the neighbour is neither leaves nor a solid block, so a canopy
 * keeps its look from outside while the inside of a forest is not meshed. Runs on the meshing threads.
 */
@Mixin(Block.class)
public abstract class LeavesBlockMixin {
	@Unique
	private static final ThreadLocal<BlockPos.MutableBlockPos> NITROGENIUM$BEYOND = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

	@Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$cullInnerLeaves(BlockState state, BlockGetter world, BlockPos pos, Direction side,
			BlockPos neighborPos, CallbackInfoReturnable<Boolean> cir) {
		if (!(state.getBlock() instanceof LeavesBlock) || !(world.getBlockState(neighborPos).getBlock() instanceof LeavesBlock)) return;
		boolean on = NitrogeniumConfig.get().leavesCulling;
		boolean keep = !on;
		if (on && Leaves.cutout()) {
			BlockPos.MutableBlockPos behind = NITROGENIUM$BEYOND.get().setWithOffset(neighborPos, side);
			BlockState beyond = world.getBlockState(behind);
			keep = !(beyond.getBlock() instanceof LeavesBlock || beyond.isSolidRender(world, behind));
		}
		Leaves.count(!keep);
		if (on) cir.setReturnValue(keep);
	}
}
