package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaves culling: faces between two leaf blocks are not meshed. The game keeps every inner leaf face, fast (opaque)
 * leaves included; a forest canopy is mostly such faces. It also draws sides of see-through blocks that lie flat against
 * a whole block. The mod's own mesher has the same rules. Runs on the meshing threads.
 */
@Mixin(Block.class)
public abstract class LeavesBlockMixin {
	@Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$cullInnerLeaves(BlockState state, BlockGetter world, BlockPos pos, Direction side, BlockPos neighborPos, CallbackInfoReturnable<Boolean> cir) {
		BlockState next = world.getBlockState(neighborPos);
		if (next.isSolidRender(world, neighborPos) || state.getBlock() instanceof LeavesBlock && next.getBlock() instanceof LeavesBlock && NitrogeniumConfig.get().leavesCulling) cir.setReturnValue(false);
	}
}
