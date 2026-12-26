package dev.nitrogenium.mesh;

import dev.nitrogenium.compat.Mixed;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.Arrays;

/**
 * Colours of grass, leaves and water in a section. Each block takes the average over the biomes around it, and the game
 * looks for each of those 25 biomes with a noise function. Most sections lie in a single biome: then there is one answer
 * for all of its blocks. At a border every biome is looked up once. The colours are the game's. One per worker thread.
 */
public final class Tints {
	private static final ColorResolver[] KINDS = {BiomeColors.GRASS_COLOR_RESOLVER, BiomeColors.FOLIAGE_COLOR_RESOLVER, BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER, BiomeColors.WATER_COLOR_RESOLVER};
	private static final int GRASS = 0, NONE = 0;

	private final ClientLevel level;
	private final int radius;
	private final long seed;
	/** Another mod mixes the colours in its own way. */
	private final boolean byGame;

	private int ox, oy, oz;
	/** Biomes of the section, numbered from 1; the colours of each that do not depend on the place ({@link #NONE}: not known yet). */
	private Biome[] biomes = new Biome[8];
	private int count;
	private int[] plain = new int[8 * KINDS.length];
	private boolean one;

	/** Biomes as the chunks keep them, one for 4x4x4 blocks, around the section. */
	private byte[] cells = new byte[0];
	/** How far the middle of each of them is moved, three numbers each; NaN: not worked out yet. */
	private double[] moved = new double[0];
	private int wide, qx, qy, qz;
	private boolean read;
	/** The biome of each column of each layer, with the border the average needs; 0: not looked up yet. */
	private final byte[] columns;
	private final int side;
	/** Finished colours of the blocks. */
	private final int[][] done = new int[KINDS.length][];
	private int filled;
	private boolean mixed;

	public Tints(ClientLevel level) {
		this.level = level;
		radius = Minecraft.getInstance().options.biomeBlendRadius().get();
		seed = level.getBiomeManager().biomeZoomSeed;
		byGame = Mixed.other(ClientLevel.class, ColorResolver.class) != null;
		side = 16 + 2 * radius;
		columns = new byte[side * side * 16];
	}

	/** The next section. */
	public void begin(int x, int y, int z) {
		ox = x << 4;
		oy = y << 4;
		oz = z << 4;
		count = 0;
		read = mixed = false;
		filled = 0;
		if (byGame) return;
		// one biome in all sections around: nothing to look for
		Holder<Biome> only = null;
		one = false;
		for (int k = z - 1; k <= z + 1; k++) {
			for (int i = x - 1; i <= x + 1; i++) {
				LevelChunk chunk = level.getChunk(i, k);
				for (int j = y - 1; j <= y + 1; j++) {
					Holder<Biome> b = single(chunk, j);
					if (b == null || only != null && b != only) return;
					only = b;
				}
			}
		}
		one = true;
		number(only.value());
	}

	private static LevelChunkSection section(LevelChunk chunk, int y) {
		return chunk.getSection(Math.clamp(chunk.getSectionIndexFromSectionY(y), 0, chunk.getSectionsCount() - 1));
	}

	/** The biome of a whole section, null if there may be more than one. */
	@SuppressWarnings("unchecked")
	private static Holder<Biome> single(LevelChunk chunk, int y) {
		if (!(section(chunk, y).getBiomes() instanceof PalettedContainer<?> c)) return null;
		PalettedContainer.Data<Holder<Biome>> d = (PalettedContainer.Data<Holder<Biome>>) c.data;
		return d.palette().getSize() == 1 ? d.palette().valueFor(0) : null;
	}

	private int number(Biome b) {
		for (int i = 0; i < count; i++) if (biomes[i] == b) return i + 1;
		if (count == biomes.length) {
			biomes = Arrays.copyOf(biomes, count * 2);
			plain = Arrays.copyOf(plain, count * 2 * KINDS.length);
		}
		biomes[count] = b;
		Arrays.fill(plain, count * KINDS.length, (count + 1) * KINDS.length, NONE);
		return ++count;
	}

	/** Colour of a block of the section (or right next to it). */
	public int at(BlockPos pos, ColorResolver resolver) {
		int kind = 0;
		while (kind < KINDS.length && KINDS[kind] != resolver) kind++;
		int x = pos.getX() - ox, y = pos.getY() - oy, z = pos.getZ() - oz;
		if (byGame || kind == KINDS.length || ((x | y | z) & ~15) != 0) return level.getBlockTint(pos, resolver);
		if (one) {
			int c = plain(1, kind);
			if (c != NONE) return c & 0xFFFFFF;
		}
		int[] done = this.done[kind];
		if (done == null) done = this.done[kind] = new int[4096];
		if ((filled >> kind & 1) == 0) {
			filled |= 1 << kind;
			Arrays.fill(done, NONE);
		}
		int i = (y << 4 | z) << 4 | x, c = done[i];
		return (c != NONE ? c : (done[i] = average(x, y, z, kind) | 0xFF000000)) & 0xFFFFFF;
	}

	/** Colour of a biome that is the same everywhere in it, {@link #NONE} if it is not. */
	private int plain(int biome, int kind) {
		int i = (biome - 1) * KINDS.length + kind, c = plain[i];
		if (c != NONE) return c;
		Biome b = biomes[biome - 1];
		if (kind == GRASS) {
			BiomeSpecialEffects.GrassColorModifier m = b.getSpecialEffects().getGrassColorModifier();
			if (m != BiomeSpecialEffects.GrassColorModifier.NONE && m != BiomeSpecialEffects.GrassColorModifier.DARK_FOREST) return NONE;
		}
		return plain[i] = KINDS[kind].getColor(b, 0.0, 0.0) | 0xFF000000;
	}

	private int average(int x, int y, int z, int kind) {
		int r = 0, g = 0, b = 0, last = 0, color = 0;
		for (int bz = z - radius; bz <= z + radius; bz++) {
			for (int bx = x - radius; bx <= x + radius; bx++) {
				int biome = one ? 1 : column(bx, y, bz);
				if (biome != last) {
					last = biome;
					color = plain(biome, kind);
				}
				int c = color;
				if (c == NONE) c = KINDS[kind].getColor(biomes[biome - 1], ox + bx, oz + bz);
				r += c >> 16 & 255;
				g += c >> 8 & 255;
				b += c & 255;
			}
		}
		int n = (radius * 2 + 1) * (radius * 2 + 1);
		return (r / n & 255) << 16 | (g / n & 255) << 8 | b / n & 255;
	}

	/** Biome at a block of the section or its border. */
	private int column(int x, int y, int z) {
		if (!mixed) {
			mixed = true;
			Arrays.fill(columns, (byte) 0);
			if (!read) read();
		}
		int i = (y * side + z + radius) * side + x + radius, b = columns[i];
		if (b == 0) columns[i] = (byte) (b = find(ox + x, oy + y, oz + z));
		return b & 255;
	}

	/** Takes the biomes around the section from the chunks. */
	private void read() {
		read = true;
		qx = ox - radius - 2 >> 2;
		qz = oz - radius - 2 >> 2;
		qy = oy - 2 >> 2;
		wide = (ox + 15 + radius - 2 >> 2) + 2 - qx;
		if (cells.length < wide * wide * 6) {
			cells = new byte[wide * wide * 6];
			moved = new double[cells.length * 3];
		}
		for (int i = 0; i < moved.length; i += 3) moved[i] = Double.NaN;
		int low = level.getMinSectionY() << 2, high = (level.getMaxSectionY() << 2) + 3;
		Holder<Biome> last = null;
		int number = 0;
		for (int k = 0; k < wide; k++) {
			for (int i = 0; i < wide; i++) {
				LevelChunk chunk = level.getChunk(qx + i >> 2, qz + k >> 2);
				for (int j = 0; j < 6; j++) {
					int q = Math.clamp(qy + j, low, high);
					Holder<Biome> b = section(chunk, q >> 2).getNoiseBiome(qx + i & 3, q & 3, qz + k & 3);
					if (b != last) {
						last = b;
						number = number(b.value());
						if (number > 255) throw new IllegalStateException("too many biomes");
					}
					cells[(j * wide + k) * wide + i] = (byte) number;
				}
			}
		}
	}

	/** The game's blurred border between biomes: the nearest of eight cells, each moved a little by its place. */
	private byte find(int x, int y, int z) {
		int i = x - 2, j = y - 2, k = z - 2, l = i >> 2, m = j >> 2, n = k >> 2;
		int at = ((m - qy) * wide + n - qz) * wide + l - qx, up = wide * wide;
		byte[] c = cells;
		byte first = c[at];
		if (first == c[at + 1] && first == c[at + wide] && first == c[at + wide + 1] && first == c[at + up] && first == c[at + up + 1] && first == c[at + up + wide] && first == c[at + up + wide + 1]) return first;
		double d = (i & 3) / 4.0, e = (j & 3) / 4.0, f = (k & 3) / 4.0, least = Double.POSITIVE_INFINITY;
		byte best = 0;
		for (int p = 0; p < 8; p++) {
			int a = p >> 2, b = p >> 1 & 1, o = p & 1, cell = at + a + b * up + o * wide, t = cell * 3;
			if (Double.isNaN(moved[t])) move(t, l + a, m + b, n + o);
			double u = f - o + moved[t + 2], v = e - b + moved[t + 1], w = d - a + moved[t], far = u * u + v * v + w * w;
			if (least > far) {
				least = far;
				best = c[cell];
			}
		}
		return best;
	}

	private void move(int to, int x, int y, int z) {
		long s = next(seed, x);
		s = next(s, y);
		s = next(s, z);
		s = next(s, x);
		s = next(s, y);
		s = next(s, z);
		moved[to] = moved(s);
		s = next(s, seed);
		moved[to + 1] = moved(s);
		moved[to + 2] = moved(next(s, seed));
	}

	private static long next(long s, long add) {
		s *= s * 6364136223846793005L + 1442695040888963407L;
		return s + add;
	}

	private static double moved(long s) {
		return (Math.floorMod(s >> 24, 1024) / 1024.0 - 0.5) * 0.9;
	}
}
