package dev.nitrogenium.far;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.TripWireHookBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.IdentityHashMap;

/** What becomes of a block when the world is made of plain cubes. Belongs to one thread. */
final class Kinds {
	/** Nothing; a cube; a layer that colours the block below; water; lava. */
	static final byte VOID = 0, CUBE = 1, LAYER = 2, WET = 3, HOT = 4;
	/** Something one can see past: grass, flowers, fences, panes, torches. */
	static final byte THIN = 5;
	/** Lies flat on something: vines, ladders, rails, torches on walls. Shown only from near by. */
	static final byte FLAT = 6;
	/** Added to a cube: only its lower half, only its upper half. */
	static final byte LOWER = 16, UPPER = 32;
	/** Added to water: something grows in it. */
	static final byte WEED = 8;

	private final IdentityHashMap<BlockState, Byte> known = new IdentityHashMap<>();

	byte of(BlockState s) {
		if (s.isAir()) return VOID;
		Byte k = known.get(s);
		if (k == null) known.put(s, k = find(s));
		return k;
	}

	/** Seagrass, kelp, corals. */
	static boolean weed(BlockState s) {
		try {
			return s.getRenderShape() == RenderShape.MODEL && s.getFluidState().getType().isSame(Fluids.WATER) && !s.getFluidState().isEmpty()
					&& s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** Whether it stands upright and has a form of its own. */
	static boolean thin(BlockState s) {
		if (weed(s)) return true;
		Block b = s.getBlock();
		if (s.getRenderShape() != RenderShape.MODEL || !s.getFluidState().isEmpty()) return false;
		if (b instanceof LeavesBlock || b instanceof VineBlock || b instanceof MultifaceBlock || b instanceof LadderBlock || b instanceof BaseFireBlock || b instanceof ButtonBlock
				|| b instanceof LeverBlock || b instanceof TripWireBlock || b instanceof TripWireHookBlock || b instanceof TrapDoorBlock) return false;
		if (s.is(BlockTags.FENCES) || s.is(BlockTags.WALLS) || b instanceof FenceGateBlock || b instanceof IronBarsBlock || b instanceof DoorBlock) return true;
		try {
			VoxelShape shape = s.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), solid = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			if (shape.isEmpty() || shape.bounds().getYsize() < 0.3) return false;
			if (solid.isEmpty()) return true;
			AABB a = solid.bounds();
			return Math.max(a.getXsize() * a.getZsize(), Math.max(a.getXsize(), a.getZsize()) * a.getYsize()) <= 0.6;
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** A cube for the far world that does not fill its block: stairs, farmland, anvils. Slabs are drawn as they are. */
	static boolean shaped(BlockState s) {
		if (s.getRenderShape() != RenderShape.MODEL || s.getBlock() instanceof LeavesBlock || s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock || !s.getFluidState().isEmpty()) return false;
		try {
			return !s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) && !thin(s);
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** Light does not get past it into a corner. */
	static boolean dims(BlockState s) {
		try {
			return s.getShadeBrightness(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0.9f;
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static byte find(BlockState s) {
		byte k = kind(s);
		return k == VOID && s.getRenderShape() == RenderShape.MODEL && s.getFluidState().isEmpty() ? FLAT : k;
	}

	private static byte kind(BlockState s) {
		FluidState f = s.getFluidState();
		boolean wet = !f.isEmpty() && f.getType().isSame(Fluids.WATER);
		if (!f.isEmpty() && !wet) return HOT;
		byte dry = wet ? weed(s) ? WET | WEED : WET : thin(s) ? THIN : VOID;
		if (s.getRenderShape() == RenderShape.INVISIBLE) return dry;
		if (s.getBlock() instanceof LeavesBlock) return CUBE;
		if (s.getBlock() instanceof CarpetBlock || s.getBlock() instanceof SnowLayerBlock && s.getValue(SnowLayerBlock.LAYERS) < 5) return wet ? WET : LAYER;
		if (dry == THIN && (s.is(BlockTags.FENCES) || s.is(BlockTags.WALLS) || s.getBlock() instanceof FenceGateBlock || s.getBlock() instanceof IronBarsBlock || s.getBlock() instanceof DoorBlock)) return dry;
		try {
			VoxelShape shape = s.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			if (shape.isEmpty()) return dry;
			AABB b = shape.bounds();
			double x = b.getXsize(), y = b.getYsize(), z = b.getZsize();
			if (y <= 0.35 || Math.max(x * z, Math.max(x * y, y * z)) <= 0.6) return dry;
			return y > 0.7 || x * z < 0.6 ? CUBE : b.minY > 0.3 ? (byte) (CUBE | UPPER) : (byte) (CUBE | LOWER);
		} catch (RuntimeException e) { // asks for its surroundings
			return s.canOcclude() ? CUBE : dry;
		}
	}
}
