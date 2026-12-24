package dev.nitrogenium.engine;

import java.util.Arrays;

/**
 * One kind of terrain (solid, with holes, translucent...): where the quads of each section lie in the heaps, and the
 * draw commands of each region.
 * <p>
 * The quads of a section are grouped by the side they face, in the order of {@link #GROUPS}: seen from far away, what
 * faces the camera then lies in one or two pieces.
 */
final class Layer {
	/** Groups: west, north, up, no side, east, south, down. */
	static final int GROUPS = 7, WEST = 0, NORTH = 1, UP = 2, NONE = 3, EAST = 4, SOUTH = 5, DOWN = 6;
	/** Fewer hidden quads than this are drawn along rather than skipped with one more command. */
	final int gap;
	/** Quads one command can draw: 16-bit indices. */
	static final int MOST = 16384;
	/** In {@link #high}: the groups do not say anything about sides. */
	static final long ALL = 1L << 63;

	final int id;
	/** Drawn far to near, every section with quads in the order of their distance. */
	final boolean sorted;
	/** Its heaps. */
	final Heaps heaps;

	/** Per section: heap range, its first quad, quads of the groups (16 bits each), heap in bits 48 to 55 of high. */
	final int[] range, base;
	final long[] low, high;
	/** Sorted layers: range in the index heap (0: quads in the order they lie there) and its first index. */
	final int[] orderRange, order;
	/** Sections with quads in this layer. */
	final long[] has;

	/** Per region: commands (first quad | heap << 32 | quads << 40), and for sorted layers their first index. */
	final long[][] commands;
	final int[][] firsts;
	final int[] count;
	/** Heap of all commands of a region, -1 if they are in several. */
	final int[] heap;

	/** What {@link Scene} put together for the GPU. */
	final Batches batches = new Batches();
	boolean changed = true;
	long quads;

	Layer(int id, boolean sorted, Heaps heaps, Grid grid, int gap) {
		this.id = id;
		this.sorted = sorted;
		this.heaps = heaps;
		this.gap = gap;
		int n = grid.slots;
		range = new int[n];
		base = new int[n];
		low = new long[n];
		high = new long[n];
		orderRange = sorted ? new int[n] : null;
		order = sorted ? new int[n] : null;
		has = new long[grid.regions * Grid.WORDS];
		commands = new long[grid.regions][];
		firsts = sorted ? new int[grid.regions][] : null;
		count = new int[grid.regions];
		heap = new int[grid.regions];
	}

	/** Quads of one group. */
	int quads(int slot, int g) {
		return (int) (g < 4 ? low[slot] >>> (g << 4) : high[slot] >>> (g - 4 << 4)) & 0xFFFF;
	}

	int quads(int slot) {
		long l = low[slot], h = high[slot];
		return (int) ((l & 0xFFFF) + (l >>> 16 & 0xFFFF) + (l >>> 32 & 0xFFFF) + (l >>> 48) + (h & 0xFFFF) + (h >>> 16 & 0xFFFF) + (h >>> 32 & 0xFFFF));
	}

	/** Adds the parts of a section that show one of the groups in {@code sides} to the commands of its region. */
	void add(int region, int slot, int sides) {
		long l = low[slot], h = high[slot];
		int at = base[slot], start = -1, end = 0;
		long where = (h >>> 48 & 255) << 32;
		if (h < 0) sides = (1 << GROUPS) - 1;
		if (sorted) {
			int n = quads(slot);
			emit(region, at, n, where, order[slot]);
			return;
		}
		for (int g = 0; g < GROUPS; g++) {
			int n = (int) ((g < 4 ? l >>> (g << 4) : h >>> (g - 4 << 4)) & 0xFFFF);
			if (n != 0) {
				if ((sides >>> g & 1) != 0) {
					if (start < 0) {
						start = at;
					} else if (at - end > gap) {
						emit(region, start, end - start, where, 0);
						start = at;
					}
					end = at + n;
				}
				at += n;
			}
		}
		if (start >= 0) emit(region, start, end - start, where, 0);
	}

	private void emit(int region, int from, int n, long where, int first) {
		int h = (int) (where >>> 32);
		int c = count[region];
		if (c == 0) heap[region] = h;
		else if (heap[region] != h) heap[region] = -1;
		int most = sorted ? 0xFFFF : MOST;
		while (n > 0) {
			int m = Math.min(n, most);
			long[] list = commands[region];
			if (list == null) commands[region] = list = new long[32];
			else if (c == list.length) commands[region] = list = Arrays.copyOf(list, c * 2);
			if (sorted) {
				int[] f = firsts[region];
				if (f == null) firsts[region] = f = new int[list.length];
				else if (f.length < list.length) firsts[region] = f = Arrays.copyOf(f, list.length);
				f[c] = first;
				first += m * 6;
			} else {
				list[c] = 0;
			}
			list[c++] = (from & 0xFFFFFFFFL) | where | (long) m << 40;
			if (!sorted) from += m;
			n -= m;
		}
		count[region] = c;
	}
}
