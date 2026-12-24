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

	/*
	 * A vertex carries two light levels as shorts of which the game uses the low bytes. The high bytes hold
	 *   lamp light: red share (6 bits), low 2 bits of the blue share
	 *   sky light:  high 4 bits of the blue share, openness of the corner (4 bits: 0 unknown, 1 dark .. 15 open)
	 * decoded in assets/nitrogenium/light/terrain.vsh.
	 */

	/** {@code light}: position of the vertex's light levels; {@code color}: from {@link BlockLightColors#colorAt}. */
	static void packLampColor(java.nio.ByteBuffer b, int light, int color) {
		b.putShort(light, (short) (b.getShort(light) & 0xFF | (color & 0xFF) << 8));
		b.putShort(light + 2, (short) (b.getShort(light + 2) & 0xF0FF | (color >> 8 & 15) << 8));
	}

	/** {@code open}: 0 a dark corner .. 1 an open one. */
	static void packOcclusion(java.nio.ByteBuffer b, int light, float open) {
		b.putShort(light + 2, (short) (b.getShort(light + 2) & 0x0FFF | openness(open) << 12));
	}

	/** Openness of a corner as the shaders read it, 1 to 15. */
	public static int openness(float open) {
		return 1 + Math.round(Math.max(0f, Math.min(1f, open)) * 14f);
	}
}
