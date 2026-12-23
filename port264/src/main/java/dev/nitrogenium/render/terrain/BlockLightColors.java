package dev.nitrogenium.render.terrain;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Colored block light. Each section build scans the light sources around it (the region the
 * builder can see: the section plus 8 blocks on every side); every block then gets the weighted
 * color of nearby sources. The color travels as a hue/saturation code in the unused high bits of
 * the block-light coordinate and is decoded by the patched terrain shader. Brightness still comes
 * from vanilla light propagation, so walls keep blocking light.
 */
public final class BlockLightColors {
	/** Light color of each listed block as linear r, g, b (precomputed once, shared read-only by workers). */
	private static final Map<Block, float[]> COLORS = new IdentityHashMap<>();
	/** Unlisted light sources: warm. */
	private static final float[] UNKNOWN = hsv(30, 0.55f);

	static {
		put(30, 0.75f, Blocks.TORCH, Blocks.WALL_TORCH, Blocks.LANTERN, Blocks.CAMPFIRE, Blocks.FIRE, Blocks.JACK_O_LANTERN, Blocks.CANDLE,
				Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER);
		put(190, 0.75f, Blocks.SOUL_TORCH, Blocks.SOUL_WALL_TORCH, Blocks.SOUL_LANTERN, Blocks.SOUL_CAMPFIRE, Blocks.SOUL_FIRE);
		put(0, 0.85f, Blocks.REDSTONE_TORCH, Blocks.REDSTONE_WALL_TORCH, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE, Blocks.REDSTONE_LAMP);
		put(18, 0.9f, Blocks.LAVA, Blocks.MAGMA_BLOCK);
		put(45, 0.6f, Blocks.GLOWSTONE, Blocks.SHROOMLIGHT, Blocks.OCHRE_FROGLIGHT);
		put(185, 0.35f, Blocks.SEA_LANTERN, Blocks.CONDUIT, Blocks.BEACON);
		put(220, 0.12f, Blocks.END_ROD);
		put(275, 0.6f, Blocks.AMETHYST_CLUSTER, Blocks.LARGE_AMETHYST_BUD, Blocks.MEDIUM_AMETHYST_BUD, Blocks.SMALL_AMETHYST_BUD,
				Blocks.CRYING_OBSIDIAN, Blocks.NETHER_PORTAL, Blocks.RESPAWN_ANCHOR, Blocks.ENDER_CHEST, Blocks.PEARLESCENT_FROGLIGHT);
		put(120, 0.55f, Blocks.VERDANT_FROGLIGHT, Blocks.GLOW_LICHEN, Blocks.SEA_PICKLE, Blocks.CAVE_VINES, Blocks.CAVE_VINES_PLANT);
		put(160, 0.55f, Blocks.SCULK_CATALYST, Blocks.SCULK_SENSOR, Blocks.CALIBRATED_SCULK_SENSOR);
		// by id: Minecraft 26.2 keeps the copper variants in a WeatheringCopperCollection
		put(50, 0.45f, byId("copper_bulb"), byId("exposed_copper_bulb"), byId("weathered_copper_bulb"), byId("oxidized_copper_bulb"),
				byId("waxed_copper_bulb"), byId("waxed_exposed_copper_bulb"), byId("waxed_weathered_copper_bulb"), byId("waxed_oxidized_copper_bulb"));
	}

	private static void put(float hue, float sat, Block... blocks) {
		float[] rgb = hsv(hue, sat);
		for (Block b : blocks) {
			if (b != null && b != Blocks.AIR) COLORS.put(b, rgb);
		}
	}

	private static Block byId(String path) {
		return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(path));
	}

	private BlockLightColors() {
	}

	/** Most emitters one section considers; lava lakes and the Nether reach it, a normal base does not. */
	static final int MAX_EMITTERS = 512;
	/** Emitters found for the section being built on this thread: x, y, z, luminance, r, g, b. */
	private static final ThreadLocal<float[]> EMITTERS = ThreadLocal.withInitial(() -> new float[7 * MAX_EMITTERS]);
	private static final ThreadLocal<int[]> COUNT = ThreadLocal.withInitial(() -> new int[1]);

	/**
	 * Per-thread memo of codes by block cell around the current section (18^3 cells: the section and
	 * one block on every side, where the points faces sample lie). A face samples the block in front
	 * of it, so neighbouring faces share cells; each cell's weighted sum over all emitters is
	 * computed once per section build instead of once per quad. {@code stamp} marks which entries
	 * belong to the current build, so nothing has to be cleared between sections.
	 */
	private static final class Memo {
		static final int SIZE = 18;
		final int[] code = new int[SIZE * SIZE * SIZE];
		final int[] stamp = new int[SIZE * SIZE * SIZE];
		int generation;
		int ox, oy, oz;
		/** Scan cursor, reused by every section build of this thread. */
		final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	}

	private static final ThreadLocal<Memo> MEMO = ThreadLocal.withInitial(Memo::new);

	public static volatile boolean enabled;
	public static final java.util.concurrent.atomic.AtomicInteger SCANS = new java.util.concurrent.atomic.AtomicInteger();
	public static final java.util.concurrent.atomic.AtomicInteger EMITTERS_FOUND = new java.util.concurrent.atomic.AtomicInteger();
	public static final java.util.concurrent.atomic.AtomicInteger CODES = new java.util.concurrent.atomic.AtomicInteger();
	public static final java.util.concurrent.atomic.AtomicInteger SEEN = new java.util.concurrent.atomic.AtomicInteger();
	public static final java.util.concurrent.atomic.AtomicInteger WRAPS = new java.util.concurrent.atomic.AtomicInteger();
	public static volatile int lastLight;
	public static volatile String consumerClass = "-";
	public static final java.util.concurrent.atomic.AtomicInteger ENCODED = new java.util.concurrent.atomic.AtomicInteger();

	private static final java.util.function.Predicate<BlockState> SHINES = s -> s.getLightEmission() > 0;

	/**
	 * Which of the 27 chunk sections around a section can hold a light source (bit (dy+1)*9 + (dz+1)*3 + dx+1),
	 * by their block palettes. The scan visits 32768 blocks; most sections have no source at all.
	 */
	private static int litSections(int ox, int oy, int oz) {
		net.minecraft.client.multiplayer.ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
		if (level == null) return -1;
		int bits = 0;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				try {
					net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk((ox >> 4) + dx, (oz >> 4) + dz);
					for (int dy = -1; dy <= 1; dy++) {
						int i = chunk.getSectionIndexFromSectionY((oy >> 4) + dy);
						if (i < 0 || i >= chunk.getSectionsCount()) continue;
						net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(i);
						if (!section.hasOnlyAir() && section.maybeHas(SHINES)) bits |= 1 << ((dy + 1) * 9 + (dz + 1) * 3 + dx + 1);
					}
				} catch (RuntimeException e) {
					// the chunk changes right now: look at all its blocks
					for (int dy = 0; dy < 3; dy++) bits |= 1 << (dy * 9 + (dz + 1) * 3 + dx + 1);
				}
			}
		}
		return bits;
	}

	/** Called at the start of a section build. */
	public static void scan(BlockAndTintGetter world, int ox, int oy, int oz) {
		int[] count = COUNT.get();
		count[0] = 0;
		if (!enabled) return;
		Memo memo = MEMO.get();
		memo.generation++;
		memo.ox = ox - 1;
		memo.oy = oy - 1;
		memo.oz = oz - 1;
		float[] e = EMITTERS.get();
		BlockPos.MutableBlockPos p = memo.cursor;
		int n = 0;
		int lit = litSections(ox, oy, oz);
		if (lit == 0) return;
		scan:
		for (int y = oy - 8; y < oy + 24; y++) {
			for (int z = oz - 8; z < oz + 24; z++) {
				int row = (((y - oy) >> 4) + 1) * 9 + (((z - oz) >> 4) + 1) * 3;
				for (int x = ox - 8; x < ox + 24; x++) {
					if ((lit >> (row + ((x - ox) >> 4) + 1) & 1) == 0) {
						x |= 15; // nothing in this chunk section shines: on to the next one
						continue;
					}
					BlockState s;
					try {
						s = world.getBlockState(p.set(x, y, z));
					} catch (Throwable t) {
						continue;
					}
					int lum = s.getLightEmission();
					if (lum <= 0) continue;
					if (n >= MAX_EMITTERS) break scan;
					float[] rgb = COLORS.getOrDefault(s.getBlock(), UNKNOWN);
					int i = n * 7;
					e[i] = x + 0.5f;
					e[i + 1] = y + 0.5f;
					e[i + 2] = z + 0.5f;
					e[i + 3] = lum;
					e[i + 4] = rgb[0];
					e[i + 5] = rgb[1];
					e[i + 6] = rgb[2];
					n++;
				}
			}
		}
		count[0] = n;
		if (n > 0) EMITTERS_FOUND.addAndGet(n);
	}

	/**
	 * Code for the high bits of block light at a block: 0 = no source nearby (shader keeps its
	 * default warm tint), else hue16 << 3 | sat3 with sat3 >= 1 (7 bits, so the short stays positive).
	 */
	public static int code(int bx, int by, int bz) {
		return codeAt(bx + 0.5f, by + 0.5f, bz + 0.5f);
	}

	/**
	 * Same as {@link #code} for any world point (the worker thread's current section). Points inside
	 * the section and its one-block border are answered per block cell from the memo.
	 */
	public static int codeAt(float cx, float cy, float cz) {
		int n = COUNT.get()[0];
		if (n == 0) return 0;
		int bx = (int) Math.floor(cx), by = (int) Math.floor(cy), bz = (int) Math.floor(cz);
		Memo memo = MEMO.get();
		int lx = bx - memo.ox, ly = by - memo.oy, lz = bz - memo.oz;
		if (lx >= 0 && ly >= 0 && lz >= 0 && lx < Memo.SIZE && ly < Memo.SIZE && lz < Memo.SIZE) {
			int idx = (ly * Memo.SIZE + lz) * Memo.SIZE + lx;
			if (memo.stamp[idx] == memo.generation) return memo.code[idx];
			int c = compute(n, bx + 0.5f, by + 0.5f, bz + 0.5f);
			memo.code[idx] = c;
			memo.stamp[idx] = memo.generation;
			return c;
		}
		return compute(n, cx, cy, cz);
	}

	private static int compute(int n, float cx, float cy, float cz) {
		float[] e = EMITTERS.get();
		float r = 0, g = 0, b = 0, wsum = 0;
		for (int k = 0; k < n; k++) {
			int i = k * 7;
			float dx = e[i] - cx, dy = e[i + 1] - cy, dz = e[i + 2] - cz;
			float d = Math.abs(dx) + Math.abs(dy) + Math.abs(dz); // light spreads in Manhattan steps
			float reach = e[i + 3] - d;
			if (reach <= 0) continue;
			float w = reach * reach;
			r += e[i + 4] * w;
			g += e[i + 5] * w;
			b += e[i + 6] * w;
			wsum += w;
		}
		if (wsum <= 0) return 0;
		r /= wsum;
		g /= wsum;
		b /= wsum;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
		float sat = max <= 0 ? 0 : (max - min) / max;
		float hue;
		if (max - min < 1e-4f) hue = 0;
		else if (max == r) hue = 60 * (((g - b) / (max - min)) % 6);
		else if (max == g) hue = 60 * ((b - r) / (max - min) + 2);
		else hue = 60 * ((r - g) / (max - min) + 4);
		if (hue < 0) hue += 360;
		int h16 = Math.round(hue / 22.5f) & 15;
		int s3 = Math.max(1, Math.min(7, Math.round(sat * 7)));
		return (h16 << 3) | s3; // 1..127, never 0

	}

	private static float[] hsv(float hue, float sat) {
		double h = ((hue % 360) + 360) % 360 / 60.0;
		double c = sat;
		double x = c * (1 - Math.abs(h % 2 - 1));
		double m = 1 - c;
		double r, g, b;
		if (h < 1) { r = c; g = x; b = 0; }
		else if (h < 2) { r = x; g = c; b = 0; }
		else if (h < 3) { r = 0; g = c; b = x; }
		else if (h < 4) { r = 0; g = x; b = c; }
		else if (h < 5) { r = x; g = 0; b = c; }
		else { r = c; g = 0; b = x; }
		return new float[]{(float) (r + m), (float) (g + m), (float) (b + m)};
	}
}
