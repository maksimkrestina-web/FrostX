package dev.nitrogenium.render.terrain;

import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Material tags for the built-in terrain shader, carried in the vertex color alpha (which terrain
 * never uses: cutout reads the texture alpha, and the shader restores 1.0):
 * <ul>
 *   <li>254 leaves and vines (the whole block sways)</li>
 *   <li>252 water</li>
 *   <li>230..250 plants: 230 + height above the ground in tenths of a block (0..2), so the shader
 *       keeps the roots still and moves the tips</li>
 * </ul>
 */
public final class TerrainMaterial {
	public static final int NONE = 0;
	public static final int LEAVES = 254;
	public static final int WATER = 252;
	public static final int PLANT = 230;
	/** Glass, stained glass, ice: clear blocks with a mirror-like surface. */
	public static final int GLASS = 228;
	/** Blocks that give light: 200 + light level (1..15). */
	public static final int EMISSIVE = 200;

	private TerrainMaterial() {
	}

	/** 0 = untagged, LEAVES, or PLANT (+10 when the block is the upper half of a tall plant). */
	public static int classify(BlockState state) {
		var b = state.getBlock();
		if (b instanceof LeavesBlock || b instanceof VineBlock) return LEAVES;
		if (b instanceof VegetationBlock) {
			if (b instanceof DoublePlantBlock && state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
					&& state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
				return PLANT + 10;
			}
			return PLANT;
		}
		if (b instanceof HalfTransparentBlock || b instanceof StainedGlassPaneBlock) return GLASS;
		int light = state.getLightEmission();
		if (light > 0) return EMISSIVE + Math.min(15, light);
		return NONE;
	}

	/** Alpha byte for a vertex of a tagged block. */
	public static int alpha(int tag, float heightInBlock, float unused) {
		if (tag == LEAVES || tag == WATER || tag < PLANT) return tag;
		float h = Math.max(0f, Math.min(1f, heightInBlock));
		int extra = tag - PLANT; // 0 or 10
		return Math.min(250, PLANT + extra + Math.round(h * 10f));
	}
}
