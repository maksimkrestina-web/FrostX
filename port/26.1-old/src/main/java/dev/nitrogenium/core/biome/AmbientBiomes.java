package dev.nitrogenium.core.biome;

import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Floating particles of a biome (spores, ash: nether biomes) are looked up at about a thousand random blocks
 * per tick, each time with the full biome search. This finds out, from the biome palettes of the chunk
 * sections around the player, whether any biome nearby has such particles at all. Client thread only.
 */
public final class AmbientBiomes {
	/** The game picks blocks up to 31 away; the biome of a block may come from a cell 2 to 6 blocks further. */
	private static final int REACH = 38;
	private static final int KEEP_TICKS = 10;

	private static Level level;
	private static int cx0, cx1, cz0, cz1, sy0, sy1, age;
	private static boolean none;
	/** What the lookup gives everywhere while {@link #none}; null = not asked yet this tick. */
	private static Object plain;

	private AmbientBiomes() {
	}

	/** Start of the tick's particle search around a block. */
	public static void begin(Level world, int x, int y, int z) {
		BiomeArea.onTick();
		plain = null;
		int x0 = (x - REACH) >> 4, x1 = (x + REACH) >> 4, z0 = (z - REACH) >> 4, z1 = (z + REACH) >> 4;
		int y0 = (y - REACH) >> 4, y1 = (y + REACH) >> 4;
		if (world == level && x0 == cx0 && x1 == cx1 && z0 == cz0 && z1 == cz1 && y0 == sy0 && y1 == sy1 && ++age < KEEP_TICKS) return;
		level = world;
		cx0 = x0;
		cx1 = x1;
		cz0 = z0;
		cz1 = z1;
		sy0 = y0;
		sy1 = y1;
		age = 0;
		none = !any(world);
	}

	private static boolean any(Level world) {
		for (int cx = cx0; cx <= cx1; cx++) {
			for (int cz = cz0; cz <= cz1; cz++) {
				LevelChunk chunk = world.getChunk(cx, cz);
				// above and below the world the biome of the last section continues
				int top = chunk.getSectionsCount() - 1;
				int i0 = clamp(chunk.getSectionIndexFromSectionY(sy0), top), i1 = clamp(chunk.getSectionIndexFromSectionY(sy1), top);
				for (int i = i0; i <= i1; i++) {
					if (chunk.getSection(i).getBiomes().maybeHas(AmbientBiomes::hasParticles)) return true;
				}
			}
		}
		return false;
	}

	private static int clamp(int i, int top) {
		return Math.max(0, Math.min(top, i));
	}

	private static boolean hasParticles(Holder<Biome> biome) {
		Biome b = biome.value();
		return b.getAttributes().contains(net.minecraft.world.attribute.EnvironmentAttributes.AMBIENT_PARTICLES);
	}

	/** The answer for every block of this tick, or null if the game has to look. */
	public static Object known() {
		return none ? plain : null;
	}

	public static void remember(Object value) {
		if (none) plain = value;
	}
}
