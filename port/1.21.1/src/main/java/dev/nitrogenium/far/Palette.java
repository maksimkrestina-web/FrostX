package dev.nitrogenium.far;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.mesh.Models;
import dev.nitrogenium.mesh.Swatch;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Everything the finest level is made of: block states together with the colour the biome gave them. Kept as text next to
 * the fields, one line for each, so it survives new versions of the game; new ones are added at the end.
 */
final class Palette implements Shell.Skin, Coarser.Colours {
	private final Path file;
	private final Map<BlockState, Map<Integer, Integer>> numbers = new HashMap<>();
	private volatile BlockState[] states = new BlockState[256];
	private volatile int[] tints = new int[256];
	private volatile Swatch[] swatches = new Swatch[256];
	/** What is known about the form of each: {@link Shell#THIN} and those after it. */
	private volatile byte[] form = new byte[256];
	private volatile int count;
	private int written;
	private int generation;

	/** @param file null: only in memory */
	Palette(Path file) {
		this.file = file;
		if (file != null && Files.exists(file)) {
			try {
				for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
					int space = line.indexOf(' ');
					if (space < 0) continue;
					BlockState s;
					try {
						s = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), line.substring(space + 1), false).blockState();
					} catch (CommandSyntaxException e) { // a block that no longer exists
						s = Blocks.STONE.defaultBlockState();
					}
					add(s, Integer.parseInt(line.substring(0, space), 16));
				}
			} catch (IOException | RuntimeException e) {
				Nitrogenium.LOGGER.warn("[Nitrogenium] {} cannot be read", file, e);
			}
		}
		written = count;
		if (count == 0) add(Blocks.STONE.defaultBlockState(), 0xffffff);
	}

	/** The number of a block with the colour of its biome (0xffffff: none). Writing thread. */
	int number(BlockState s, int tint) {
		if (s.getBlock() instanceof LeavesBlock) s = s.getBlock().defaultBlockState();
		Map<Integer, Integer> m = numbers.get(s);
		Integer n = m == null ? null : m.get(tint);
		return n != null ? n : add(s, tint);
	}

	private int add(BlockState s, int tint) {
		int n = count;
		if (n == states.length) {
			tints = Arrays.copyOf(tints, n * 2);
			swatches = Arrays.copyOf(swatches, n * 2);
			form = Arrays.copyOf(form, n * 2);
			states = Arrays.copyOf(states, n * 2);
		}
		states[n] = s;
		tints[n] = tint;
		form[n] = (byte) form(s);
		numbers.computeIfAbsent(s, k -> new HashMap<>(4)).putIfAbsent(tint, n);
		count = n + 1;
		return n;
	}

	private static int form(BlockState s) {
		if (Kinds.thin(s)) return isPlant(s) ? Shell.THIN | Shell.PLANT : Shell.THIN;
		int f = Kinds.dims(s) ? Shell.DIMS : 0;
		if (s.getBlock() instanceof LeavesBlock) return f | Shell.LEAF;
		if (Kinds.shaped(s)) return f | Shell.SHAPED;
		return f;
	}

	/** Has to be on the disk before any field that uses it. Writing thread. */
	void save() {
		if (file == null || written == count) return;
		StringBuilder b = new StringBuilder();
		for (int i = written; i < count; i++) b.append(Integer.toHexString(tints[i])).append(' ').append(BlockStateParser.serialize(states[i])).append('\n');
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, b, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			written = count;
		} catch (IOException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] {} cannot be written", file, e);
		}
	}

	int size() {
		return count;
	}

	/** Whether all blocks of a field of level 0 have been looked at; asks for the others. Any thread. */
	synchronized boolean known(Field f) {
		if (generation != Swatch.generation()) {
			generation = Swatch.generation();
			swatches = new Swatch[states.length];
		}
		boolean all = true;
		int before = -1;
		Swatch[] w = swatches;
		for (long r : f.runs) {
			int m = Field.matter(r);
			if (m == before || m >= count) continue;
			before = m;
			if (w[m] == null) all &= (w[m] = Swatch.of(states[m], (form[m] & Shell.THIN) != 0)) != null;
		}
		return all;
	}

	/** Which of its pictures a side shows. */
	private static int view(int side) {
		return side == Shell.UP ? 0 : side == Shell.DOWN ? 1 : side == Shell.WEST || side == Shell.EAST || side == Shell.ACROSS_X ? 2 : 3;
	}

	@Override
	public long skin(int matter, int side) {
		Swatch w = matter < count ? swatches[matter] : null;
		if (w == null) return 0x808080L;
		if (w.holes) {
			if ((side & Shell.HOLED) != 0) {
				int h = 1 + w.number * Swatch.VIEWS + 1;
				return (long) (h >= Pictures.PLACES ? 0 : h) << 32 | (w.tinted ? tints[matter] : 0xffffff);
			}
			if (side == Shell.DOWN) side = Shell.UP;
		}
		side &= ~Shell.HOLED;
		int n = 1 + w.number * Swatch.VIEWS + view(side);
		if (side >= Shell.ACROSS_Z) return (long) (n >= Pictures.PLACES ? 0 : n) << 32 | (w.tinted ? tints[matter] : 0xffffff);
		return plain || n >= Pictures.PLACES ? w.colour(view(side), tints[matter]) : (long) n << 32 | tints[matter];
	}

	/** Blocks are one colour each, without their pictures. */
	volatile boolean plain;
	/** The game also draws the sides where two blocks of leaves touch. */
	volatile boolean between;

	private static boolean isPlant(BlockState s) {
		try {
			return s.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO).isEmpty() && s.getLightEmission() < 7;
		} catch (RuntimeException e) {
			return false;
		}
	}

	@Override
	public boolean plant(int matter) {
		return matter < count && (form[matter] & Shell.PLANT) != 0;
	}

	@Override
	public int form(int matter) {
		if (matter >= count) return 0;
		int f = form[matter];
		if ((f & Shell.LEAF) == 0 || plain) return f;
		Swatch w = swatches[matter];
		return w != null && w.holes && w.number * Swatch.VIEWS + 2 < Pictures.PLACES ? f | Shell.HOLES | (between ? Shell.INNER : 0) : f;
	}

	@Override
	public boolean model(int matter, int x, int y, int z, Models.To to) {
		return matter < count && Models.draw(states[matter], x, y, z, to);
	}

	@Override
	public int tint(int matter) {
		return matter < count ? tints[matter] : 0xffffff;
	}

	@Override
	public int hides(int matter) {
		Swatch w = matter < count ? swatches[matter] : null;
		return w == null || (form[matter] & Shell.PLANT) == 0 ? 0 : w.hides;
	}

	@Override
	public int colour(int matter, boolean side) {
		Swatch w = matter < count ? swatches[matter] : null;
		return w == null ? 0x808080 : w.colour(side ? 2 : 0, tints[matter]);
	}
}
