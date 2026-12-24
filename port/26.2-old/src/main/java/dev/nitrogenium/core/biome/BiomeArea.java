package dev.nitrogenium.core.biome;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

/**
 * Whether a patch of blocks lies in one biome. Biomes are stored per 4x4x4 blocks and the game blurs the
 * borders by picking one of the eight cells around a block, with a costly noise function each time. If all
 * cells that can be picked hold the same biome, that is the answer for every block of the patch. The last
 * patch is remembered per thread: neighbouring columns mostly ask about the same cells.
 */
public final class BiomeArea {
	private static final class Last {
		BiomeManager manager;
		int x0, x1, y0, z0, z1, epoch;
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
	public static Holder<Biome> single(BiomeManager manager, int x0, int x1, int y, int z0, int z1) {
		int qx0 = (x0 - 2) >> 2, qx1 = ((x1 - 2) >> 2) + 1;
		int qy0 = (y - 2) >> 2;
		int qz0 = (z0 - 2) >> 2, qz1 = ((z1 - 2) >> 2) + 1;
		int now = epoch;
		Last l = LAST.get();
		if (l.manager == manager && l.epoch == now && l.x0 == qx0 && l.x1 == qx1 && l.y0 == qy0 && l.z0 == qz0 && l.z1 == qz1) return l.biome;
		Holder<Biome> first = manager.getNoiseBiomeAtQuart(qx0, qy0, qz0);
		search:
		for (int qx = qx0; qx <= qx1; qx++) {
			for (int qz = qz0; qz <= qz1; qz++) {
				if (manager.getNoiseBiomeAtQuart(qx, qy0, qz) != first || manager.getNoiseBiomeAtQuart(qx, qy0 + 1, qz) != first) {
					first = null;
					break search;
				}
			}
		}
		l.manager = manager;
		l.epoch = now;
		l.x0 = qx0;
		l.x1 = qx1;
		l.y0 = qy0;
		l.z0 = qz0;
		l.z1 = qz1;
		l.biome = first;
		return first;
	}
}
