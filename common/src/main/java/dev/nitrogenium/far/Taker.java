package dev.nitrogenium.far;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LayerLightEventListener;

/**
 * Turns a chunk into columns of runs. Caves no daylight gets into are filled: nobody will look into them from far away, and
 * without them there is little left. Inside the ground, where nothing can be seen, the block above simply goes on.
 */
final class Taker {
	private static final int W = 18, OPEN = 8;

	private final Kinds kinds = new Kinds();
	private final Field.Columns out = new Field.Columns(16);
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	/** The chunk and one column more on each side: kind of the block, and whether it is open to the sky. */
	private byte[] cells = new byte[0];
	private int height;
	private boolean daylight;
	private LayerLightEventListener lampLight, skyLight;

	/** Which of the eight chunks around are there; how far the game mixes the colours of biomes. */
	private final boolean[] there = new boolean[9];
	private int blend;

	/**
	 * A place whose colour is mixed only from chunks that are there: at the edge of the known world the game would mix in the
	 * colour of plains, and a green seam would stay for ever.
	 */
	private BlockPos known(int bx, int bz, int x, int y, int z) {
		if (blend == 0) return pos.set(bx + x, y, bz + z);
		int w = x < blend ? 0 : 1, e = x > 15 - blend ? 2 : 1, n = z < blend ? 0 : 1, s = z > 15 - blend ? 2 : 1;
		if (w == 0 && !there[3]) x = blend;
		if (e == 2 && !there[5]) x = 15 - blend;
		if (n == 0 && !there[1]) z = blend;
		if (s == 2 && !there[7]) z = 15 - blend;
		// a corner: the chunk across it
		if (w == 0 && n == 0 && !there[0] || w == 0 && s == 2 && !there[6]) x = Math.max(x, blend);
		if (e == 2 && n == 0 && !there[2] || e == 2 && s == 2 && !there[8]) x = Math.min(x, 15 - blend);
		return pos.set(bx + x, y, bz + z);
	}

	/** @param around the chunks to the north, south, west and east, null if they are not there; {@code corners} the four others, north before south, west before east */
	Field.Columns take(ClientLevel level, LevelChunk chunk, LevelChunk[] around, boolean[] corners, Palette palette) {
		for (int i = 0; i < 4; i++) {
			there[new int[]{1, 7, 3, 5}[i]] = around[i] != null;
			there[new int[]{0, 2, 6, 8}[i]] = corners[i];
		}
		blend = Minecraft.getInstance().options.biomeBlendRadius().get();
		int low = level.getMinY(), high = low;
		for (int i = 0; i < 256; i++) high = Math.max(high, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4) + 1);
		height = Math.max(1, high - low + 1);
		if (cells.length < W * W * height) cells = new byte[W * W * height];
		daylight = level.dimensionType().hasSkyLight();
		lampLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
		skyLight = level.getLightEngine().getLayerListener(LightLayer.SKY);
		int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) look(chunk, bx, bz, x, z, low);
		for (int i = 0; i < 16; i++) {
			look(around[0], bx, bz, i, -1, low);
			look(around[1], bx, bz, i, 16, low);
			look(around[2], bx, bz, -1, i, low);
			look(around[3], bx, bz, 16, i, low);
		}
		BlockColors colors = Minecraft.getInstance().getBlockColors();
		BlockState water = Blocks.WATER.defaultBlockState();
		out.clear();
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				int c = at(x, z);
				long run = 0L;
				boolean any = false;
				for (int i = height - 1; i >= 0; i--) {
					byte cell = cells[c + i];
					int kind = cell & 7, y = low + i;
					boolean open = (cell & OPEN) != 0;
					if (open && kind != Kinds.WET) {
						if (any) out.add(run);
						any = false;
						if (kind == Kinds.THIN) {
							BlockState s = chunk.getBlockState(pos.set(bx + x, y, bz + z));
							int tint = colors.getColor(s, level, known(bx, bz, x, y, z), 0);
							pos.set(bx + x, y, bz + z);
							run = Field.run(palette.number(s, tint == -1 ? 0xffffff : tint(tint)), (lampLight.getLightValue(pos) + 2) / 3, sky(daylight ? skyLight.getLightValue(pos) : 15), Field.THIN, y, y + 1);
							long last = out.last();
							if (last != 0L && Field.bottom(last) == y + 1 && Field.look(last) == Field.look(run)) out.change(Coarser.longer(last, y));
							else out.add(run);
						}
						continue;
					}
					long now;
					if (open) {
						int tint = level.getBlockTint(known(bx, bz, x, y, z), BiomeColors.WATER_COLOR_RESOLVER);
						if (any && Field.kind(run) == Field.WATER) {
							run = Coarser.longer(run, y);
							continue;
						}
						now = Field.run(palette.number(water, tint(tint)), 0, 7, Field.WATER, y, y + 1);
					} else {
						int lamp = -1, sky = 0;
						// from which sides can it be seen, and how light is it there
						for (int d = 0; d < 6; d++) {
							int n = d < 2 ? c + i + (d == 0 ? 1 : -1) : c + i + (d == 2 ? -W : d == 3 ? W : d == 4 ? -1 : 1) * height;
							if (d == 0 && i == height - 1) {
								lamp = Math.max(lamp, 0);
								sky = 15;
								continue;
							}
							if (d == 1 && i == 0 || (cells[n] & OPEN) == 0) continue;
							pos.set(bx + x + (d == 4 ? -1 : d == 5 ? 1 : 0), y + (d == 0 ? 1 : d == 1 ? -1 : 0), bz + z + (d == 2 ? -1 : d == 3 ? 1 : 0));
							if (d > 1 && around[d - 2] == null && (d == 2 ? z == 0 : d == 3 ? z == 15 : d == 4 ? x == 0 : x == 15)) { // the edge of the known world
								lamp = Math.max(lamp, 0);
								sky = 15;
								continue;
							}
							lamp = Math.max(lamp, lampLight.getLightValue(pos));
							sky = Math.max(sky, daylight ? skyLight.getLightValue(pos) : 15);
						}
						if (lamp < 0 && any && Field.kind(run) != Field.WATER && (run & Field.RAISED) == 0) { // hidden: the one above goes on
							run = Coarser.longer(run, y);
							continue;
						}
						BlockState s = chunk.getBlockState(pos.set(bx + x, y, bz + z));
						if ((kind != Kinds.CUBE && kind != Kinds.HOT)) s = Blocks.STONE.defaultBlockState();
						boolean glows = kind == Kinds.HOT || s.getLightEmission() >= 10;
						if (i + 1 < height && (cells[c + i + 1] & 7) == Kinds.LAYER) s = chunk.getBlockState(pos.set(bx + x, y + 1, bz + z));
						int tint = colors.getColor(s, level, known(bx, bz, x, y, z), 0);
						now = Field.run(palette.number(s, tint == -1 ? 0xffffff : tint(tint)), Math.max(0, lamp + 2) / 3, sky(sky), glows ? Field.GLOW : Field.SOLID, y, y + 1);
						if ((cell & Kinds.LOWER) != 0) now |= Field.LOWER;
						if ((cell & Kinds.UPPER) != 0) now |= Field.RAISED;
					}
					if (any && Field.look(run) == Field.look(now) && ((now & Field.LOWER | run & Field.RAISED | now & Field.RAISED) == 0)) {
						run = Coarser.longer(run, y);
					} else {
						if (any) out.add(run);
						run = now;
						any = true;
					}
				}
				if (any) out.add(run);
				out.next();
			}
		}
		return out;
	}

	private static int sky(int level) {
		return level > 11 ? 7 : level > 7 ? 5 : level > 3 ? 3 : 1;
	}

	/** Four neighbouring shades of a colour are one: otherwise every biome border would fill the palette. */
	private static int tint(int c) {
		return c & 0xfcfcfc | 0x020202;
	}

	private int at(int x, int z) {
		return ((z + 1) * W + x + 1) * height;
	}

	private void look(LevelChunk chunk, int bx, int bz, int x, int z, int low) {
		int c = at(x, z);
		if (chunk == null) { // the edge of the known world stands open
			java.util.Arrays.fill(cells, c, c + height, (byte) OPEN);
			return;
		}
		boolean above = true, sky = true;
		int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) - low;
		for (int i = height - 1; i >= 0; i--) {
			byte kind = i > top ? Kinds.VOID : kinds.of(chunk.getBlockState(pos.set(bx + x, low + i, bz + z)));
			if (sky && (kind == Kinds.VOID || kind == Kinds.THIN)) { // nothing has been above it yet
				cells[c + i] = (byte) (kind | OPEN);
				continue;
			}
			sky = false;
			boolean open = false;
			if (kind == Kinds.WET) open = above || !daylight || skyLight.getLightValue(pos) > 0;
			else if (kind == Kinds.VOID || kind == Kinds.LAYER || kind == Kinds.THIN) open = !daylight || skyLight.getLightValue(pos) > 0;
			cells[c + i] = (byte) (kind | (open ? OPEN : 0));
			above = open;
		}
	}
}
