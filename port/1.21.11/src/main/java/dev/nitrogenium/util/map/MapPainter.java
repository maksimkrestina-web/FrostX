package dev.nitrogenium.util.map;

import dev.nitrogenium.mesh.TopView;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;

/**
 * Colours for the maps, in two steps:
 * <ol>
 *   <li>{@link #paint} looks down each column of a chunk as a bird would: every block adds the colour of its own texture
 *       ({@link TopView}), tinted by the biome it stands in, for as much as it covers. Through leaves, glass and water one
 *       sees what is below. Runs on the thread of {@link MapTiles}.</li>
 *   <li>{@link #shade} is pure arithmetic on what was found: light from the north-west on the slopes and a bright line where
 *       water meets land. No world access, so tiles can be shaded again at any time.</li>
 * </ol>
 */
final class MapPainter {
	/** Height of an unloaded column. */
	static final int NONE = Integer.MIN_VALUE;
	/** Bit in the flags of a column: its surface is water. */
	static final int WATER = 1;
	/** Under a roof of bedrock: how far below the player the ground is looked for. */
	private static final int DOWN = 64;
	/** Blocks (not air) one column looks through at most. */
	private static final int THROUGH = 48;

	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	private float r, g, b, left;

	/** What was found. */
	final int[] height = new int[256], rgb = new int[256];
	final byte[] flags = new byte[256];

	/**
	 * Fills the arrays with a chunk. False if some of its blocks have not been looked at yet: then it has to be done again.
	 *
	 * @param from height to look down from, {@link #NONE}: from the sky
	 */
	boolean paint(ClientLevel level, LevelChunk chunk, int from) {
		boolean whole = true;
		// not from the game's map of heights: in chunks that were made in two goes it can be wrong
		int sky = level.getMinY() + (chunk.getHighestFilledSectionIndex() + 1) * 16 - 1;
		int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				int top = from != NONE ? from : sky;
				whole &= column(level, chunk, bx + x, bz + z, top, from != NONE, z * 16 + x);
			}
		}
		return whole;
	}

	private boolean column(ClientLevel level, LevelChunk chunk, int x, int z, int top, boolean cave, int i) {
		r = g = b = 0f;
		left = 1f;
		int high = NONE, first = NONE, bottom = cave ? Math.max(level.getMinY(), top - DOWN) : level.getMinY(), seen = 0;
		boolean wet = false, water = false, whole = true, wall = false;
		float wr = 0f, wg = 0f, wb = 0f;
		for (int y = top; y >= bottom && left > 0.03f && seen < THROUGH; y--) {
			BlockState s = chunk.getBlockState(pos.set(x, y, z));
			if (s.isAir()) {
				wet = false;
				continue;
			}
			if (seen++ == 0) first = y;
			TopView v = TopView.of(s);
			if (v == null) {
				whole = false;
				continue;
			}
			if (cave && y == top && v.cover > 0.9f) wall = true;
			FluidState f = s.getFluidState();
			if (!f.isEmpty()) {
				if (!f.is(FluidTags.WATER)) {
					add(0.72f, 0.16f, 0.015f, 1f); // lava
					if (high == NONE) high = y;
					break;
				}
				if (!wet) {
					// the surface: sky in it, the biome's own water below
					wet = true;
					int c = level.getBlockTint(pos, BiomeColors.WATER_COLOR_RESOLVER);
					wr = TopView.light(c >> 16 & 255) * 0.62f;
					wg = TopView.light(c >> 8 & 255) * 0.66f;
					wb = TopView.light(c & 255) * 0.72f;
					if (high == NONE) {
						high = y;
						water = true;
					}
					add(wr * 1.25f + 0.02f, wg * 1.25f + 0.03f, wb * 1.2f + 0.04f, 0.55f);
				}
				// each block of water takes some light away and is a little darker than the one above
				float dark = Math.max(0.35f, 1f - (high - y) * 0.035f);
				add(wr * dark, wg * dark, wb * dark, 0.2f);
			} else {
				wet = false;
			}
			if (v.cover > 0f) {
				float a = v.r, c = v.g, d = v.b;
				if (v.tinted()) {
					int t = v.tint(level, pos);
					a += v.tr * TopView.light(t >> 16 & 255);
					c += v.tg * TopView.light(t >> 8 & 255);
					d += v.tb * TopView.light(t & 255);
				}
				r += left * a;
				g += left * c;
				b += left * d;
				left *= 1f - v.cover;
				if (high == NONE && (v.cover >= 0.5f || left < 0.5f)) high = y;
			}
		}
		if (left == 1f) { // nothing there: the void, or a deep pit under the player
			height[i] = NONE;
			rgb[i] = 0;
			flags[i] = whole ? 0 : (byte) 0;
			return whole;
		}
		// what is left of the light finds nothing any more
		float k = 1f / Math.max(0.25f, 1f - left * 0.6f) * (wall ? 0.22f : 1f);
		height[i] = high == NONE ? first : high;
		rgb[i] = number(r * k) << 16 | number(g * k) << 8 | number(b * k);
		flags[i] = (byte) (TileStore.KNOWN | (water ? WATER : 0));
		return whole;
	}

	private void add(float red, float green, float blue, float cover) {
		r += left * cover * red;
		g += left * cover * green;
		b += left * cover * blue;
		left *= 1f - cover;
	}

	/** Light as a number from 0 to 255. */
	private static int number(float light) {
		return light <= 0f ? 0 : Math.min(255, (int) (Math.sqrt(light) * 255f + 0.5f));
	}

	/**
	 * Final ARGB of one column. {@code north}/{@code west}: heights next to it ({@link #NONE} when unknown, then the
	 * column's own is used); {@code northLand}/{@code westLand}: known and not water (shore line).
	 */
	static int shade(int rgb, int y, boolean water, int north, int west, boolean northLand, boolean westLand) {
		if (water) return 0xFF000000 | (northLand || westLand ? mix(rgb, 0xCFEFFF, 0.18f) : rgb);
		if (north == NONE) north = y;
		if (west == NONE) west = y;
		// steep or not so steep reads the same from above, up or down does not
		float slope = (y - north) * 0.6f + (y - west) * 0.45f;
		float k = 1.02f + slope / (1f + Math.abs(slope)) * (slope > 0 ? 0.2f : 0.3f);
		// a touch lighter on high ground, so mountains read without contour lines
		k *= 0.98f + 0.07f * Math.max(0f, Math.min(1f, (y - 64) / 128f));
		return 0xFF000000 | scale(rgb, k);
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
}
