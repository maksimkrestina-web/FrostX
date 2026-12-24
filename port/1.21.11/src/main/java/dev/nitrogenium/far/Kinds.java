package dev.nitrogenium.far;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.IdentityHashMap;

/** What becomes of a block when the world is made of plain cubes. Belongs to one thread. */
final class Kinds {
	/** Nothing (air, plants, fences); a cube; a layer that colours the block below; water; lava. */
	static final byte VOID = 0, CUBE = 1, LAYER = 2, WET = 3, HOT = 4;

	private final IdentityHashMap<BlockState, Byte> known = new IdentityHashMap<>();

	byte of(BlockState s) {
		if (s.isAir()) return VOID;
		Byte k = known.get(s);
		if (k == null) known.put(s, k = find(s));
		return k;
	}

	private static byte find(BlockState s) {
		FluidState f = s.getFluidState();
		boolean wet = !f.isEmpty() && f.getType().isSame(Fluids.WATER);
		if (!f.isEmpty() && !wet) return HOT;
		byte dry = wet ? WET : VOID;
		if (s.getRenderShape() == RenderShape.INVISIBLE) return dry;
		if (s.getBlock() instanceof LeavesBlock) return CUBE;
		if (s.getBlock() instanceof CarpetBlock || s.getBlock() instanceof SnowLayerBlock && s.getValue(SnowLayerBlock.LAYERS) < 5) return wet ? WET : LAYER;
		if (s.is(BlockTags.FENCES) || s.getBlock() instanceof FenceGateBlock) return dry;
		try {
			VoxelShape shape = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			if (shape.isEmpty()) return dry;
			AABB b = shape.bounds();
			double x = b.getXsize(), y = b.getYsize(), z = b.getZsize();
			return y > 0.35 && Math.max(x * z, Math.max(x * y, y * z)) > 0.6 ? CUBE : dry;
		} catch (RuntimeException e) { // asks for its surroundings
			return s.canOcclude() ? CUBE : dry;
		}
	}
}
