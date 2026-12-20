package dev.nitrogenium.util.map;

import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/**
 * Terrain colours for the minimap and the full-screen map. Rows are painted north to south, so the
 * north and west neighbours of a pixel are already known: they drive a soft hill shade lit from the
 * north-west. Water fades from a clear, bottom-tinted turquoise to deep navy with depth and gets a
 * light shore line; land colours are the game's map colours, a little richer.
 */
final class MapPainter {
	/** Height of an unloaded column. */
	static final int NONE = Integer.MIN_VALUE;

	final int width;
	final int[] heights;
	final boolean[] water;
	private final BlockPos.Mutable pos = new BlockPos.Mutable();

	MapPainter(int width, int height) {
		this.width = width;
		this.heights = new int[width * height];
		this.water = new boolean[width * height];
	}

	/** ARGB of one column, or 0 (transparent) when its chunk is not loaded. */
	int paint(ClientWorld world, int wx, int wz, int col, int row, boolean nether, int playerY) {
		int idx = row * width + col;
		if (!world.getChunkManager().isChunkLoaded(wx >> 4, wz >> 4)) {
			heights[idx] = NONE;
			water[idx] = false;
			return 0;
		}
		int y;
		if (nether) {
			y = playerY + 1;
			int bottom = playerY - 48;
			while (y > bottom && world.getBlockState(pos.set(wx, y, wz)).isAir()) y--;
		} else {
			y = world.getTopY(Heightmap.Type.WORLD_SURFACE, wx, wz) - 1;
		}
		BlockState state = world.getBlockState(pos.set(wx, y, wz));
		MapColor mc = state.getMapColor(world, pos);
		for (int i = 0; i < 3 && mc == MapColor.CLEAR && y > world.getBottomY(); i++) {
			y--;
			state = world.getBlockState(pos.set(wx, y, wz));
			mc = state.getMapColor(world, pos);
		}
		heights[idx] = y;
		int north = row > 0 ? heights[idx - width] : y;
		int west = col > 0 ? heights[idx - 1] : y;
		boolean northLand = row > 0 && north != NONE && !water[idx - width];
		boolean westLand = col > 0 && west != NONE && !water[idx - 1];
		if (north == NONE) north = y;
		if (west == NONE) west = y;

		if (!state.getFluidState().isEmpty() && mc == MapColor.WATER_BLUE) {
			water[idx] = true;
			int depth = 0;
			BlockState below = state;
			while (depth < 24) {
				below = world.getBlockState(pos.set(wx, y - depth - 1, wz));
				if (below.getFluidState().isEmpty()) break;
				depth++;
			}
			int bottom = below.getMapColor(world, pos).color;
			// shallow: the bottom shows through a clear turquoise; deep: navy
			int shallow = mix(scale(bottom, 1.05f), 0x3CB4D2, 0.55f);
			int mid = 0x2477B3, deep = 0x132E5C;
			float k = Math.min(1f, depth / 14f);
			int rgb = k < 0.35f ? mix(shallow, mid, k / 0.35f) : mix(mid, deep, (k - 0.35f) / 0.65f);
			if (northLand || westLand) rgb = mix(rgb, 0xD8F3FF, 0.32f); // shore line
			return 0xFF000000 | rgb;
		}
		water[idx] = false;
		// hill shade from the north-west, continuous rather than the map item's three steps
		float slope = (y - north) * 0.075f + (y - west) * 0.055f;
		float k = 0.93f + Math.max(-0.3f, Math.min(0.2f, slope));
		// a touch lighter on high ground, so mountains read without contour lines
		k *= 0.97f + 0.06f * Math.max(0f, Math.min(1f, (y - 64) / 96f));
		return 0xFF000000 | saturate(scale(mc.color, k));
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
	private static int saturate(int rgb) {
		int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
		int l = (r * 54 + g * 183 + b * 19) >> 8;
		r = Math.max(0, Math.min(255, l + (r - l) * 4 / 3));
		g = Math.max(0, Math.min(255, l + (g - l) * 4 / 3));
		b = Math.max(0, Math.min(255, l + (b - l) * 4 / 3));
		return (r << 16) | (g << 8) | b;
	}
}
