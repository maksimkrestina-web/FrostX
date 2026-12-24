package dev.nitrogenium.engine;

import java.util.Arrays;

/**
 * Which sections can be seen from somewhere in the camera's section, whatever the camera looks at. A line of sight only
 * ever moves away from the camera, along every axis, so the search does too: it goes through the sections shell by
 * shell, and when it comes to a section it already knows every face one can look in through. It passes on to the faces
 * that can be seen from those inside the section.
 * <p>
 * Runs on a thread of its own ({@link Sight}); reads the grid while the main thread may change it.
 */
final class Occlusion {
	/** Faces as the game numbers them; {@link Grid#links} has six bits for each face one looks in through. */
	static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;

	/** What one search found. */
	static final class Result {
		/** Sections that can be seen, as a mask. */
		final long[] reach;
		/** Seen sections without a mesh, nearest first. */
		int[] missing = new int[1024];
		int missingCount, seen, epoch;
		int x, y, z;
		boolean open;
		long nanos;

		Result(Grid grid) {
			reach = new long[grid.regions * Grid.WORDS];
		}

		private void missing(int slot) {
			if (missingCount == missing.length) missing = Arrays.copyOf(missing, missingCount * 2);
			missing[missingCount++] = slot;
		}
	}

	private final Grid grid;
	private final int side, height;
	/** Faces the search came in through, for the shell being collected. */
	private final byte[] in;
	private final int[] slotX, slotZ, slotY;
	private final byte[] goX, goZ, goY;
	private final boolean[] far;
	private int[] shell = new int[4096], next = new int[4096];
	private int nextCount;

	Occlusion(Grid grid) {
		this.grid = grid;
		side = 2 * grid.distance + 1;
		height = grid.height;
		in = new byte[side * side * height];
		slotX = new int[side];
		slotZ = new int[side];
		slotY = new int[height];
		goX = new byte[side];
		goZ = new byte[side];
		goY = new byte[height];
		far = new boolean[side * side];
		for (int y = 0; y < height; y++) slotY[y] = grid.up(0, y);
	}

	/**
	 * @param open   nothing hides anything (the camera is inside a block)
	 * @param blocks how far one can see in blocks; sections beyond are left out
	 */
	void search(Result out, int cx, int cy, int cz, boolean open, float blocks) {
		long start = System.nanoTime();
		Grid g = grid;
		out.epoch = g.epoch;
		out.x = cx;
		out.y = cy;
		out.z = cz;
		out.open = open;
		Arrays.fill(out.reach, 0L);
		out.missingCount = 0;
		int d = g.distance, side = this.side, ox = cx - d, oz = cz - d;
		for (int i = 0; i < side; i++) {
			slotX[i] = Math.floorMod((ox + i) >> 3, g.across) * Grid.SECTIONS + ((ox + i) & 7);
			slotZ[i] = Math.floorMod((oz + i) >> 3, g.across) * g.across * Grid.SECTIONS + (((oz + i) & 7) << 3);
			// away from the camera only, and never over the edge
			goX[i] = (byte) ((i <= d && i > 0 ? 1 << WEST : 0) | (i >= d && i < side - 1 ? 1 << EAST : 0));
			goZ[i] = (byte) ((i <= d && i > 0 ? 1 << NORTH : 0) | (i >= d && i < side - 1 ? 1 << SOUTH : 0));
		}
		int cyi = cy - g.minY;
		for (int y = 0; y < height; y++) {
			goY[y] = (byte) ((y <= cyi && y > 0 ? 1 << DOWN : 0) | (y >= cyi && y < height - 1 ? 1 << UP : 0));
		}
		// the nearest point of a column is at least this far away wherever the camera is in its section
		float reach = blocks / 16f;
		for (int z = 0; z < side; z++) {
			int dz = Math.max(0, Math.abs(z - d) - 1);
			for (int x = 0; x < side; x++) {
				int dx = Math.max(0, Math.abs(x - d) - 1);
				far[z * side + x] = dx * dx + dz * dz > reach * reach;
			}
		}

		int count = 0, seen = 0;
		nextCount = 0;
		boolean outside = cyi < 0 || cyi >= height;
		int enterY = cyi < 0 ? 0 : height - 1, face = cyi < 0 ? DOWN : UP;
		if (!outside) {
			in[index(d, cyi, d)] = (byte) 128; // from inside: every face
			push(d, cyi, d);
		}
		// from above or below the world one looks into every column of the outer layer; shell n are those n columns away
		int seeds = outside ? 2 * d : -1;
		for (int level = 0; nextCount > 0 || level <= seeds; level++) {
			if (level <= seeds) seed(level, enterY, face);
			int[] t = shell;
			shell = next;
			next = t;
			count = nextCount;
			nextCount = 0;
			for (int i = 0; i < count; i++) {
				int p = shell[i], x = p & 255, z = p >> 8 & 255, y = p >> 16, node = index(x, y, z);
				int from = in[node];
				in[node] = 0;
				if (far[z * side + x]) continue;
				int slot = slotX[x] + slotZ[z] + slotY[y];
				out.reach[slot >> 6] |= 1L << slot;
				seen++;
				long l = g.links[slot];
				if (!open && l == 0) {
					if (!Grid.has(g.built, slot)) out.missing(slot);
					continue;
				}
				int go = goX[x] | goY[y] | goZ[z];
				if (open) {
					if (!Grid.has(g.built, slot)) out.missing(slot);
				} else if (l != Grid.OPEN && from >= 0) {
					int to = 0;
					for (int f = from; f != 0; f &= f - 1) to |= (int) (l >>> 6 * Integer.numberOfTrailingZeros(f)) & 63;
					go &= to;
				}
				if ((go & 1 << WEST) != 0) pass(x - 1, y, z, node - 1, EAST);
				if ((go & 1 << EAST) != 0) pass(x + 1, y, z, node + 1, WEST);
				if ((go & 1 << NORTH) != 0) pass(x, y, z - 1, node - side, SOUTH);
				if ((go & 1 << SOUTH) != 0) pass(x, y, z + 1, node + side, NORTH);
				if ((go & 1 << DOWN) != 0) pass(x, y - 1, z, node - side * side, UP);
				if ((go & 1 << UP) != 0) pass(x, y + 1, z, node + side * side, DOWN);
			}
		}
		out.seen = seen;
		out.nanos = System.nanoTime() - start;
	}

	private int index(int x, int y, int z) {
		return (y * side + z) * side + x;
	}

	private void seed(int level, int y, int face) {
		int d = grid.distance;
		for (int dx = -Math.min(level, d); dx <= Math.min(level, d); dx++) {
			int dz = level - Math.abs(dx);
			if (dz > d) continue;
			pass(d + dx, y, d + dz, index(d + dx, y, d + dz), face);
			if (dz != 0) pass(d + dx, y, d - dz, index(d + dx, y, d - dz), face);
		}
	}

	private void pass(int x, int y, int z, int node, int face) {
		if (in[node] == 0) push(x, y, z);
		in[node] |= (byte) (1 << face);
	}

	private void push(int x, int y, int z) {
		if (nextCount == next.length) next = Arrays.copyOf(next, nextCount * 2);
		next[nextCount++] = x | z << 8 | y << 16;
	}
}
