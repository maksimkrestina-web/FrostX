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
 * looks for each of those 25 biomes in the chunks. Most sections lie in a single biome: then there is one answer for all of
 * its blocks. At a border every biome is looked up once. The colours are the game's. One per worker thread.
 */
public final class Tints {
	private static final ColorResolver[] KINDS = {BiomeColors.GRASS_COLOR_RESOLVER, BiomeColors.FOLIAGE_COLOR_RESOLVER, BiomeColors.DRY_FOLIAGE_COLOR_RESOLVER, BiomeColors.WATER_COLOR_RESOLVER};
	private static final int GRASS = 0, NONE = 0;

	private final ClientLevel level;
	private final int radius;
	/** Another mod mixes the colours in its own way. */
	private final boolean byGame;

	private int ox, oy, oz;
	/** Biomes of the section, numbered from 1; the colours of each that do not depend on the place ({@link #NONE}: not known yet). */
	private Biome[] biomes = new Biome[8];
	private int count;
	private int[] plain = new int[8 * KINDS.length];
	private boolean one;

	/** The chunks around, row by row. */
	private final LevelChunk[] chunks = new LevelChunk[9];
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
		mixed = false;
		filled = 0;
		if (byGame) return;
		// one biome in all sections around: nothing to look for
		Holder<Biome> only = null;
		one = false;
		boolean same = true;
		for (int n = 0; n < 9; n++) {
			LevelChunk chunk = chunks[n] = level.getChunk(x + n % 3 - 1, z + n / 3 - 1);
			if (!same) continue;
			Holder<Biome> b = single(chunk, y);
			if (b == null || only != null && b != only) same = false;
			only = b;
		}
		if (!same) return;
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
			BiomeSpecialEffects.GrassColorModifier m = b.getSpecialEffects().grassColorModifier();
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
		}
		int i = (y * side + z + radius) * side + x + radius, b = columns[i];
		if (b == 0) columns[i] = (byte) (b = find(x, y, z));
		return b & 255;
	}

	/** The biome the chunk keeps for a block. */
	private int find(int x, int y, int z) {
		LevelChunk chunk = chunks[(z + 16 >> 4) * 3 + (x + 16 >> 4)];
		int n = number(chunk.getBiome(ox + x, oy + y, oz + z).value());
		if (n > 255) throw new IllegalStateException("too many biomes");
		return n;
	}
}
