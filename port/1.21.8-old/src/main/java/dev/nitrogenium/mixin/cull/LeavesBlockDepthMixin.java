package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Leaves culling. Fast (opaque) leaves: every face between two leaf blocks is dropped. Fancy leaves, with depth: a face between two leaf blocks is dropped only when the leaf block it
 * faces is itself covered on the far side (by leaves or a solid block). The first layer of inner
 * faces stays, so through the gaps of fancy leaves one still sees leaves, not a hollow canopy with
 * the sky behind it; the bulk of a forest's inner faces still goes.
 * <p>
 * Decided where the mesher asks whether to draw a face ({@code shouldDrawFace}, HEAD, with the world
 * and the neighbour's position at hand) and only for leaf-against-leaf faces; everything else is left
 * to vanilla. 1.21.10 has no separate leaf face check to fall back on. Runs on the meshing threads.
 */
@Mixin(ModelBlockRenderer.class)
public abstract class LeavesBlockDepthMixin {
	@Unique
	private static final ThreadLocal<BlockPos.MutableBlockPos> NITROGENIUM$BEYOND = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

	@Inject(method = "shouldRenderFace", at = @At("HEAD"), cancellable = true, require = 0)
	private static void nitrogenium$depthCulling(BlockAndTintGetter world, BlockState state, boolean cull, Direction side, BlockPos pos,
			CallbackInfoReturnable<Boolean> cir) {
		if (!cull || !(state.getBlock() instanceof LeavesBlock) || !NitrogeniumConfig.get().leavesCulling) return;
		BlockState next = world.getBlockState(pos);
		if (!(next.getBlock() instanceof LeavesBlock)) return;
		// 1.21.10 keeps every inner face of fast (opaque) leaves too; there they can never be seen
		if (!dev.nitrogenium.compat.Leaves.cutout()) {
			cir.setReturnValue(false);
			return;
		}
		BlockState beyond = world.getBlockState(NITROGENIUM$BEYOND.get().setWithOffset(pos, side));
		cir.setReturnValue(!(beyond.getBlock() instanceof LeavesBlock || beyond.isSolidRender()));
	}
}
