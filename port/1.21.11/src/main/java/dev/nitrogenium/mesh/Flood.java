package dev.nitrogenium.mesh;

/**
 * Which faces of a section can see each other through its open blocks. The open blocks of a row of sixteen are a number,
 * so a whole row is filled at once.
 */
final class Flood {
	private static final int DOWN = 1, UP = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32;
	/** All pairs of the six faces. */
	private static final long ALL = (1L << 36) - 1;

	/** For each row (y * 16 + z): open blocks nobody has been to, and those still to be spread from. */
	private final int[] open = new int[256], pending = new int[256], queue = new int[256];

	/**
	 * @param closed a bit for every block nothing can be seen through (y, z, x)
	 * @return a bit for every pair of faces, {@code a + 6 * b}
	 */
	long links(long[] closed) {
		int n = 0;
		for (long w : closed) n += Long.bitCount(w);
		if (n < 256) return ALL;
		if (n == 4096) return 0L;
		for (int r = 0; r < 256; r++) open[r] = (int) (~closed[r >> 2] >>> ((r & 3) << 4)) & 0xFFFF;
		long links = 0;
		for (int r = 0; r < 256; r++) {
			int y = r >> 4, z = r & 15, edge = y == 0 || y == 15 || z == 0 || z == 15 ? 0xFFFF : 0x8001;
			for (int s; (s = open[r] & edge) != 0; ) links |= pairs(fill(r, Integer.lowestOneBit(s)));
		}
		return links;
	}

	/** Fills the open space around a block; which faces it reaches. */
	private int fill(int row, int block) {
		int[] open = this.open, pending = this.pending, queue = this.queue;
		int faces = 0, n = 0;
		pending[row] = block;
		queue[n++] = row;
		while (n > 0) {
			int r = queue[--n], o = open[r], s = pending[r] & o;
			pending[r] = 0;
			if (s == 0) continue;
			for (int before = 0; s != before; ) {
				before = s;
				s |= (s << 1 | s >> 1) & o;
			}
			open[r] = o & ~s;
			if ((s & 1) != 0) faces |= WEST;
			if ((s & 0x8000) != 0) faces |= EAST;
			if ((r & 15) == 0) faces |= NORTH;
			else n = add(r - 1, s, n);
			if ((r & 15) == 15) faces |= SOUTH;
			else n = add(r + 1, s, n);
			if (r < 16) faces |= DOWN;
			else n = add(r - 16, s, n);
			if (r >= 240) faces |= UP;
			else n = add(r + 16, s, n);
		}
		return faces;
	}

	private int add(int r, int s, int n) {
		s &= open[r];
		if (s == 0) return n;
		if (pending[r] == 0) queue[n++] = r;
		pending[r] |= s;
		return n;
	}

	private static long pairs(int faces) {
		long l = 0;
		for (int b = 0; b < 6; b++) if ((faces >> b & 1) != 0) l |= (long) faces << b * 6;
		return l;
	}
}
