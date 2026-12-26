package dev.nitrogenium.far;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LayerLightEventListener;

import java.util.Arrays;

/**
 * Turns a loaded chunk into columns of runs: what can be seen from outside, everything the light of the sky does not reach is
 * left out. Below the last section with daylight nothing is looked at, which is most of a chunk. Runs on its own thread while the
 * main thread may change the chunk; what comes out wrong then comes again with the change. One of these belongs to one thread.
 */
final class Taker {
	/** Added to the kind of a cell: one can see it from outside. */
	private static final int OPEN = 64;
	private static final int W = 18;
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	private final Field.Columns out = new Field.Columns(16);
	private final Kinds kinds = new Kinds();
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
	/** The chunk and one column more on each side: kind of the block, and whether it is open to the sky. */
	private byte[] cells = new byte[0];
	private int low, height;
	private boolean daylight;
	private LayerLightEventListener lampLight, skyLight;
	/** What grows in the water that is being gone through. */
	private long[] weeds = new long[16];
	private int growing;

	/** The chunk, then those to the north, south, west and east: their blocks and their light, section by section. */
	private final LevelChunk[] chunks = new LevelChunk[5];
	private final LevelChunkSection[][] sections = new LevelChunkSection[5][];
	private final DataLayer[][] lamps = new DataLayer[5][], skies = new DataLayer[5][];
	private int bottom, bx, bz;

	/** Which of the eight chunks around are there; how far the game mixes the colours of biomes. */
	private final boolean[] there = new boolean[9];
	private int blend;

	/**
	 * A place whose colour is mixed only from chunks that are there: at the edge of the known world the game would mix in the
	 * colour of plains, and a green seam would stay for ever.
	 */
	private BlockPos known(int x, int y, int z) {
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
			chunks[i + 1] = around[i];
		}
		chunks[0] = chunk;
		blend = Minecraft.getInstance().options.biomeBlendRadius().get();
		daylight = level.dimensionType().hasSkyLight();
		lampLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
		skyLight = level.getLightEngine().getLayerListener(LightLayer.SKY);
		bx = chunk.getPos().getMinBlockX();
		bz = chunk.getPos().getMinBlockZ();
		bottom = level.getMinY() >> 4;
		int floor = level.getMinY(), high = floor;
		for (int i = 0; i < 256; i++) high = Math.max(high, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4) + 1);
		read(level.getSectionsCount());
		low = daylight ? Math.max(floor, dark() - 1) : floor;
		height = Math.max(1, high - low + 1);
		if (cells.length < W * W * height) cells = new byte[W * W * height];
		for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) look(0, x, z);
		for (int i = 0; i < 16; i++) {
			look(1, i, -1);
			look(2, i, 16);
			look(3, -1, i);
			look(4, 16, i);
		}
		BlockColors colors = Minecraft.getInstance().getBlockColors();
		BlockState water = Blocks.WATER.defaultBlockState();
		out.clear();
		growing = 0;
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				column(level, x, z, palette, colors, water, floor);
				out.next();
			}
		}
		Arrays.fill(chunks, null);
		Arrays.fill(sections, null);
		Arrays.fill(lamps, null);
		Arrays.fill(skies, null);
		return out;
	}

	private void read(int count) {
		for (int i = 0; i < 5; i++) {
			LevelChunk c = chunks[i];
			sections[i] = c == null ? null : c.getSections();
			lamps[i] = new DataLayer[count];
			skies[i] = new DataLayer[count];
			if (c == null) continue;
			for (int s = 0; s < count; s++) {
				SectionPos p = SectionPos.of(c.getPos(), bottom + s);
				lamps[i][s] = lampLight.getDataLayerData(p);
				skies[i][s] = skyLight.getDataLayerData(p);
			}
		}
	}

	/** The height below which no section has any light of the sky. */
	private int dark() {
		int s = 0;
		for (; s < skies[0].length; s++) {
			for (int i = 0; i < 5; i++) if (chunks[i] != null && (skies[i][s] == null || !skies[i][s].isEmpty())) return bottom + s << 4;
		}
		return bottom + s << 4;
	}

	private BlockState state(int c, int x, int y, int z) {
		LevelChunkSection s = sections[c][(y >> 4) - bottom];
		return s.hasOnlyAir() ? AIR : s.getBlockState(x & 15, y & 15, z & 15);
	}

	/** Light at a place of one of the chunks; {@code x} and {@code z} as seen from the one in the middle. */
	private int sky(int c, int x, int y, int z) {
		if (!daylight) return 15;
		int i = (y >> 4) - bottom;
		DataLayer d = i < 0 || i >= skies[c].length ? null : skies[c][i];
		return d != null ? d.get(x & 15, y & 15, z & 15) : skyLight.getLightValue(pos.set(bx + x, y, bz + z));
	}

	private int lamp(int c, int x, int y, int z) {
		int i = (y >> 4) - bottom;
		DataLayer d = i < 0 || i >= lamps[c].length ? null : lamps[c][i];
		return d != null ? d.get(x & 15, y & 15, z & 15) : lampLight.getLightValue(pos.set(bx + x, y, bz + z));
	}

	private static int chunk(int x, int z) {
		return z < 0 ? 1 : z > 15 ? 2 : x < 0 ? 3 : x > 15 ? 4 : 0;
	}

	/** The colour a block gives its model at a place, -1 for none. */
	private static int own(BlockColors colors, BlockState s, ClientLevel level, BlockPos at) {
		BlockTintSource t = colors.getTintSource(s, 0);
		return t == null ? -1 : t.colorInWorld(s, level, at);
	}

	private void column(ClientLevel level, int x, int z, Palette palette, BlockColors colors, BlockState water, int floor) {
		int c = at(x, z);
		long run = 0L;
		boolean any = false;
		for (int i = height - 1; i >= 0; i--) {
			byte cell = cells[c + i];
			int kind = cell & 7, y = low + i;
			boolean open = (cell & OPEN) != 0;
			if (open && kind != Kinds.WET) {
				if (any) done(run);
				any = false;
				if (kind == Kinds.THIN || kind == Kinds.FLAT) {
					BlockState s = state(0, x, y, z);
					int tint = own(colors, s, level, known(x, y, z));
					run = Field.run(palette.number(s, tint == -1 ? 0xffffff : tint(tint)), lamp(0, x, y, z), sky(0, x, y, z), Field.THIN, y, y + 1);
					long last = out.last();
					if (last != 0L && Field.bottom(last) == y + 1 && Field.look(last) == Field.look(run)) out.change(Coarser.longer(last, y));
					else out.add(run);
				}
				continue;
			}
			long now;
			if (open) {
				if ((cell & Kinds.WEED) != 0) {
					if (any && Field.kind(run) != Field.WATER) {
						done(run);
						any = false;
					}
					BlockState s = state(0, x, y, z);
					int tint = own(colors, s, level, known(x, y, z));
					grows(Field.run(palette.number(s, tint == -1 ? 0xffffff : tint(tint)), lamp(0, x, y, z), sky(0, x, y, z), Field.THIN, y, y + 1));
				}
				int tint = level.getBlockTint(known(x, y, z), BiomeColors.WATER_COLOR_RESOLVER);
				if (any && Field.kind(run) == Field.WATER) {
					run = Coarser.longer(run, y);
					continue;
				}
				now = Field.run(palette.number(water, tint(tint)), 0, 15, Field.WATER, y, y + 1);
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
					int nx = x + (d == 4 ? -1 : d == 5 ? 1 : 0), ny = y + (d == 0 ? 1 : d == 1 ? -1 : 0), nz = z + (d == 2 ? -1 : d == 3 ? 1 : 0), o = chunk(nx, nz);
					if (chunks[o] == null) { // the edge of the known world
						lamp = Math.max(lamp, 0);
						sky = 15;
						continue;
					}
					lamp = Math.max(lamp, lamp(o, nx, ny, nz));
					sky = Math.max(sky, sky(o, nx, ny, nz));
				}
				if (lamp < 0 && any && Field.kind(run) != Field.WATER && (run & Field.RAISED) == 0) { // hidden: the one above goes on
					run = Coarser.longer(run, y);
					continue;
				}
				BlockState s = state(0, x, y, z);
				if (kind != Kinds.CUBE && kind != Kinds.HOT) s = Blocks.STONE.defaultBlockState();
				boolean glows = kind == Kinds.HOT || s.getLightEmission() >= 10;
				if (i + 1 < height && (cells[c + i + 1] & 7) == Kinds.LAYER) s = state(0, x, y + 1, z);
				int tint = own(colors, s, level, known(x, y, z));
				now = Field.run(palette.number(s, tint == -1 ? 0xffffff : tint(tint)), Math.max(0, lamp), sky, glows ? Field.GLOW : Field.SOLID, y, y + 1);
				if ((cell & Kinds.LOWER) != 0) now |= Field.LOWER;
				if ((cell & Kinds.UPPER) != 0) now |= Field.RAISED;
			}
			if (any && Field.look(run) == Field.look(now) && (now & Field.LOWER | run & Field.RAISED | now & Field.RAISED) == 0) {
				run = Coarser.longer(run, y);
			} else {
				if (any) done(run);
				run = now;
				any = true;
			}
		}
		// what lies in the dark below goes on to the end of the world
		if (any) done(low > floor && Field.kind(run) != Field.WATER && (run & Field.RAISED) == 0 ? Coarser.longer(run, floor) : run);
	}

	private void grows(long weed) {
		if (growing > 0) {
			long last = weeds[growing - 1];
			if (Field.bottom(last) == Field.top(weed) && Field.matter(last) == Field.matter(weed)) {
				weeds[growing - 1] = Coarser.longer(last, Field.bottom(weed));
				return;
			}
		}
		if (growing == weeds.length) weeds = Arrays.copyOf(weeds, growing * 2);
		weeds[growing++] = weed;
	}

	/** A run is complete; what grows in water comes after it, inside of it. */
	private void done(long run) {
		out.add(run);
		if (Field.kind(run) != Field.WATER) return;
		for (int i = 0; i < growing; i++) out.add(weeds[i]);
		growing = 0;
	}

	/** Four neighbouring shades of a colour are one: otherwise every biome border would fill the palette. */
	private static int tint(int c) {
		return c & 0xfcfcfc | 0x020202;
	}

	private int at(int x, int z) {
		return ((z + 1) * W + x + 1) * height;
	}

	private void look(int c, int x, int z) {
		int at = at(x, z);
		if (chunks[c] == null) { // the edge of the known world stands open
			Arrays.fill(cells, at, at + height, (byte) OPEN);
			return;
		}
		boolean above = true, clear = true;
		int top = chunks[c].getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) - low;
		LevelChunkSection[] blocks = sections[c];
		if (top < height - 1) Arrays.fill(cells, at + Math.max(0, top + 1), at + height, (byte) OPEN);
		LevelChunkSection section = null;
		DataLayer light = null;
		boolean empty = false;
		int in = Integer.MIN_VALUE;
		for (int i = Math.min(height - 1, top); i >= 0; i--) {
			int y = low + i, s = (y >> 4) - bottom;
			if (s != in) {
				in = s;
				section = blocks[s];
				empty = section.hasOnlyAir();
				light = daylight ? skies[c][s] : null;
			}
			byte kind = empty ? Kinds.VOID : kinds.of(section.getBlockState(x & 15, y & 15, z & 15));
			boolean past = kind == Kinds.VOID || kind == Kinds.THIN || kind == Kinds.FLAT, wet = (kind & 7) == Kinds.WET;
			if (clear && past) { // nothing has been above it yet
				cells[at + i] = (byte) (kind | OPEN);
				continue;
			}
			clear = false;
			boolean open = false;
			if (past || kind == Kinds.LAYER || wet) {
				open = wet && above || !daylight || (light != null ? light.get(x & 15, y & 15, z & 15) : skyLight.getLightValue(pos.set(bx + x, y, bz + z))) > 0;
			}
			cells[at + i] = (byte) (kind | (open ? OPEN : 0));
			above = open;
		}
	}
}
