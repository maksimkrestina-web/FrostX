package dev.nitrogenium.util.map;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * Terrain colours for the minimap and the full-screen map, in two steps:
 * <ol>
 *   <li>{@link #sample}: reads one column of the world (client thread only) and stores its height,
 *       whether it is water, and its base colour. Water already gets its depth colour here
 *       (clear turquoise over the bottom when shallow, navy when deep).</li>
 *   <li>{@link #shade}: pure arithmetic on stored samples: a soft hill shade lit from the
 *       north-west (using the north and west neighbours), a little extra saturation, and a light
 *       shore line where water meets land. No world access, so tiles can be re-shaded any time.</li>
 * </ol>
 */
final class MapPainter {
	/** Height of an unloaded column. */
	static final int NONE = Integer.MIN_VALUE;
	/** Bit in the sample flags: the column is water. */
	static final int WATER = 1;

	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

	/** Last column read by {@link #sample}. */
	int height;
	int rgb;
	boolean water;

	/** Reads one column; false when its chunk is not loaded. Client thread only. */
	boolean sample(ClientLevel world, int wx, int wz, boolean nether, int playerY) {
		if (!world.getChunkSource().hasChunk(wx >> 4, wz >> 4)) return false;
		int y;
		if (nether) {
			// under the bedrock roof: the first solid block at and below the player's height
			y = playerY + 1;
			int bottom = playerY - 48;
			while (y > bottom && world.getBlockState(pos.set(wx, y, wz)).isAir()) y--;
		} else {
			y = world.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
		}
		BlockState state = world.getBlockState(pos.set(wx, y, wz));
		MapColor mc = state.getMapColor(world, pos);
		for (int i = 0; i < 3 && mc == MapColor.NONE && y > world.getMinBuildHeight(); i++) {
			y--;
			state = world.getBlockState(pos.set(wx, y, wz));
			mc = state.getMapColor(world, pos);
		}
		height = y;
		if (!state.getFluidState().isEmpty() && mc == MapColor.WATER) {
			water = true;
			int depth = 0;
			BlockState below = state;
			while (depth < 24) {
				below = world.getBlockState(pos.set(wx, y - depth - 1, wz));
				if (below.getFluidState().isEmpty()) break;
				depth++;
			}
			rgb = waterColor(below.getMapColor(world, pos).col, depth);
		} else {
			water = false;
			rgb = mc.col;
		}
		return true;
	}

	/** Clear turquoise over the bottom when shallow, deep navy at 14+ blocks. */
	static int waterColor(int bottom, int depth) {
		int shallow = mix(scale(bottom, 1.05f), 0x3CB4D2, 0.55f);
		int mid = 0x2477B3, deep = 0x132E5C;
		float k = Math.min(1f, depth / 14f);
		return k < 0.35f ? mix(shallow, mid, k / 0.35f) : mix(mid, deep, (k - 0.35f) / 0.65f);
	}

	/**
	 * Final ARGB of one sampled column. {@code north}/{@code west}: neighbour heights ({@link #NONE}
	 * when unknown, then the column's own height is used); {@code northLand}/{@code westLand}: the
	 * neighbour is known and not water (shore line).
	 */
	static int shade(int rgb, int y, boolean water, int north, int west, boolean northLand, boolean westLand) {
		if (water) {
			int c = (northLand || westLand) ? mix(rgb, 0xD8F3FF, 0.32f) : rgb;
			return 0xFF000000 | c;
		}
		if (north == NONE) north = y;
		if (west == NONE) west = y;
		// hill shade from the north-west, continuous rather than the map item's three steps
		float slope = (y - north) * 0.075f + (y - west) * 0.055f;
		float k = 0.93f + Math.max(-0.3f, Math.min(0.2f, slope));
		// a touch lighter on high ground, so mountains read without contour lines
		k *= 0.97f + 0.06f * Math.max(0f, Math.min(1f, (y - 64) / 96f));
		return 0xFF000000 | saturate(scale(rgb, k));
	}

	static int scale(int rgb, float k) {
		int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * k));
		int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * k));
		int b = Math.min(255, (int) ((rgb & 0xFF) * k));
		return (r << 16) | (g << 8) | b;
	}

	static int mix(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
		int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
		int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
		return (r << 16) | (g << 8) | bl;
	}

	/** Map colours are muted: more saturation so the map reads at a glance. */
	static int saturate(int rgb) {
		int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
		int l = (r * 54 + g * 183 + b * 19) >> 8;
		r = Math.max(0, Math.min(255, l + (r - l) * 4 / 3));
		g = Math.max(0, Math.min(255, l + (g - l) * 4 / 3));
		b = Math.max(0, Math.min(255, l + (b - l) * 4 / 3));
		return (r << 16) | (g << 8) | b;
	}
}
