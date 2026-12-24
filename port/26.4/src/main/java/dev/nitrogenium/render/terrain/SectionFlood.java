package dev.nitrogenium.render.terrain;

import java.util.BitSet;

/**
 * Which faces of a chunk section can see each other through its open blocks, the step of a section build that
 * feeds the visibility search of the renderer. Same flood fill as the game's, on plain arrays: a bit per block,
 * a stack of block indices (x + z * 16 + y * 256) and a bit per face instead of sets and queues of objects.
 */
public final class SectionFlood {
	private static final int DOWN = 1, UP = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32;

	private final long[] closed = new long[64];
	private final short[] stack = new short[4096];

	private static final ThreadLocal<SectionFlood> LOCAL = ThreadLocal.withInitial(SectionFlood::new);

	private SectionFlood() {
	}

	/** Starts with the blocks nothing can be seen through. */
	public static SectionFlood of(BitSet opaque) {
		SectionFlood f = LOCAL.get();
		long[] words = opaque.toLongArray();
		System.arraycopy(words, 0, f.closed, 0, words.length);
		java.util.Arrays.fill(f.closed, words.length, 64, 0L);
		return f;
	}

	/** Opaque and already filled blocks. */
	public BitSet closed() {
		return BitSet.valueOf(closed);
	}

	boolean visited(int index) {
		return (closed[index >> 6] >> index & 1L) != 0;
	}

	/** Fills the open space around a block; bit n of the result = the space touches the face with 3D data value n. */
	public int fill(int start) {
		long[] c = closed;
		short[] st = stack;
		int n = 0, faces = 0;
		c[start >> 6] |= 1L << start;
		st[n++] = (short) start;
		while (n > 0) {
			int i = st[--n];
			int x = i & 15, z = i >> 4 & 15, y = i >> 8;
			if (x == 0) faces |= WEST;
			else n = push(c, st, n, i - 1);
			if (x == 15) faces |= EAST;
			else n = push(c, st, n, i + 1);
			if (z == 0) faces |= NORTH;
			else n = push(c, st, n, i - 16);
			if (z == 15) faces |= SOUTH;
			else n = push(c, st, n, i + 16);
			if (y == 0) faces |= DOWN;
			else n = push(c, st, n, i - 256);
			if (y == 15) faces |= UP;
			else n = push(c, st, n, i + 256);
		}
		return faces;
	}

	private static int push(long[] c, short[] st, int n, int i) {
		long bit = 1L << i;
		if ((c[i >> 6] & bit) != 0) return n;
		c[i >> 6] |= bit;
		st[n] = (short) i;
		return n + 1;
	}
}
