package dev.nitrogenium.core.biome;

import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Whether a patch of blocks lies in one biome. Minecraft 26.4 stores a biome per block; the palette of a
 * chunk section tells whether the section has only one. The last patch is remembered per thread:
 * neighbouring blocks mostly ask about the same sections.
 */
public final class BiomeArea {
	private static final class Last {
		Level level;
		int x0, x1, y, z0, z1, epoch;
		Holder<Biome> biome;
	}

	private static final ThreadLocal<Last> LAST = ThreadLocal.withInitial(Last::new);
	/** Advances every client tick, so a changed biome is noticed at once. */
	private static volatile int epoch;

	private BiomeArea() {
	}

	public static void onTick() {
		epoch++;
	}

	/** The biome of all blocks x0..x1, z0..z1 on layer y, or null if there may be more than one. */
	public static Holder<Biome> single(Level level, int x0, int x1, int y, int z0, int z1) {
		int sx0 = x0 >> 4, sx1 = x1 >> 4, sy = y >> 4, sz0 = z0 >> 4, sz1 = z1 >> 4;
		int now = epoch;
		Last l = LAST.get();
		if (l.level == level && l.epoch == now && l.x0 == sx0 && l.x1 == sx1 && l.y == sy && l.z0 == sz0 && l.z1 == sz1) return l.biome;
		Holder<Biome> biome = null;
		search:
		for (int sx = sx0; sx <= sx1; sx++) {
			for (int sz = sz0; sz <= sz1; sz++) {
				Holder<Biome> b = section(level, sx, sy, sz);
				if (b == null || (biome != null && b != biome)) {
					biome = null;
					break search;
				}
				biome = b;
			}
		}
		l.level = level;
		l.epoch = now;
		l.x0 = sx0;
		l.x1 = sx1;
		l.y = sy;
		l.z0 = sz0;
		l.z1 = sz1;
		l.biome = biome;
		return biome;
	}

	private static Holder<Biome> section(Level level, int sx, int sy, int sz) {
		ChunkAccess chunk = level.getChunk(sx, sz, ChunkStatus.BIOMES, false);
		if (chunk == null) return null;
		int i = chunk.getSectionIndexFromSectionY(sy);
		if (i < 0 || i >= chunk.getSectionsCount()) return null;
		var biomes = chunk.getSection(i).getBiomes();
		Holder<Biome> first = biomes.get(0, 0, 0);
		return biomes.maybeHas(b -> b != first) ? null : first;
	}
}
