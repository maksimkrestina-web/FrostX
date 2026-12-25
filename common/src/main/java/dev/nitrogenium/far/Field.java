package dev.nitrogenium.far;

import java.util.Arrays;

/**
 * A square of the explored world, 64 by 64 columns, each a list of runs from the top down. A column stands for one block
 * at level 0 and for twice as many each way at every further level; heights are in blocks at all of them. Never changes once
 * made, so any thread may read it.
 * <p>A run: what it is made of (24 bits: at level 0 a number of {@link Palette}, else a colour), light of lamps and of the
 * sky (0 to 15 as the game counts it; the last bit of each lies at the other end), kind (2 bits), where it begins and ends (12
 * bits each), and whether it is half a block lower at its top or higher at its bottom (slabs).
 */
public final class Field {
	public static final int BITS = 6, N = 1 << BITS;
	public static final int SOLID = 0, WATER = 1, GLOW = 2;
	/** Plants, fences, torches: seen through, drawn as two upright pictures. Only at level 0. */
	public static final int THIN = 3;
	/** Flags: the top is half a block lower, the bottom half a block higher. */
	static final long LOWER = 1L << 56, RAISED = 1L << 57;
	/** Added to heights. */
	static final int UP = 2048;
	private static final int[] NONE = new int[N * N + 1];

	/** Runs of column z * N + x: from start[i] to start[i + 1]. */
	final int[] start;
	final long[] runs;

	Field(int[] start, long[] runs) {
		this.start = start;
		this.runs = runs;
	}

	static final Field EMPTY = new Field(NONE, new long[0]);

	static long run(int matter, int lamp, int sky, int kind, int bottom, int top) {
		return matter & 0xffffffL | (long) (lamp >> 1) << 24 | (long) (sky >> 1) << 27 | (long) kind << 30 | (long) (bottom + UP) << 32 | (long) (top + UP) << 44
				| (long) (lamp & 1) << 58 | (long) (sky & 1) << 59;
	}

	static int matter(long r) {
		return (int) r & 0xffffff;
	}

	static int lamp(long r) {
		return (int) (r >>> 23) & 14 | (int) (r >>> 58) & 1;
	}

	static int sky(long r) {
		return (int) (r >>> 26) & 14 | (int) (r >>> 59) & 1;
	}

	static int kind(long r) {
		return (int) (r >>> 30) & 3;
	}

	/** The lowest block of it. */
	static int bottom(long r) {
		return ((int) (r >>> 32) & 4095) - UP;
	}

	/** The first block above it. */
	static int top(long r) {
		return ((int) (r >>> 44) & 4095) - UP;
	}

	/** Where it ends and begins in half blocks. */
	static int top2(long r) {
		return top(r) * 2 - ((int) (r >>> 56) & 1);
	}

	static int bottom2(long r) {
		return bottom(r) * 2 + ((int) (r >>> 57) & 1);
	}

	/** All but where it is. */
	static long look(long r) {
		return r & (0xffffffffL | 3L << 58);
	}

	/** The same with another kind. */
	static long kind(long r, int kind) {
		return r & ~(3L << 30) | (long) kind << 30;
	}

	boolean isEmpty() {
		return runs.length == 0;
	}

	/** Where the ground of a column ends, plants left out; {@code none} if there is nothing. */
	int height(int x, int z, int none) {
		int i = z * N + x;
		for (int k = start[i]; k < start[i + 1]; k++) if (kind(runs[k]) != THIN) return top(runs[k]);
		return none;
	}

	/** The same with some of its columns, a square, taken from somewhere else. This one if nothing changes. */
	Field with(int x0, int z0, Columns c) {
		int n = c.n;
		boolean same = true;
		for (int z = 0; z < n && same; z++) {
			for (int x = 0; x < n && same; x++) {
				int i = (z0 + z) * N + x0 + x, j = z * n + x;
				same = Arrays.equals(runs, start[i], start[i + 1], c.runs, c.start[j], c.start[j + 1]);
			}
		}
		if (same) return this;
		int[] s = new int[N * N + 1];
		long[] r = new long[runs.length + c.start[n * n]];
		int k = 0;
		for (int z = 0; z < N; z++) {
			for (int x = 0; x < N; x++) {
				int i = z * N + x;
				s[i] = k;
				long[] from = runs;
				int a = start[i], b = start[i + 1];
				if (x >= x0 && x < x0 + n && z >= z0 && z < z0 + n) {
					int j = (z - z0) * n + x - x0;
					from = c.runs;
					a = c.start[j];
					b = c.start[j + 1];
				}
				System.arraycopy(from, a, r, k, b - a);
				k += b - a;
			}
		}
		s[N * N] = k;
		return new Field(s, Arrays.copyOf(r, k));
	}

	int bytes() {
		return 16400 + runs.length * 8;
	}

	/** A square of columns being made. */
	static final class Columns {
		final int n;
		final int[] start;
		long[] runs = new long[2048];
		private int count, column;

		Columns(int n) {
			this.n = n;
			start = new int[n * n + 1];
		}

		void clear() {
			count = column = 0;
		}

		void add(long run) {
			if (count == runs.length) runs = Arrays.copyOf(runs, count * 2);
			runs[count++] = run;
		}

		/** The last run of the column so far, 0 if it has none. */
		long last() {
			return count > start[column] ? runs[count - 1] : 0L;
		}

		void change(long last) {
			runs[count - 1] = last;
		}

		/** The column is done. */
		void next() {
			start[++column] = count;
		}
	}
}
