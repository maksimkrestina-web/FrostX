package dev.nitrogenium.engine;

import java.util.Arrays;

/**
 * The sections around the camera, in flat arrays. A section's place in them is its <i>slot</i>; it depends only on the
 * section's coordinates, so nothing moves when the camera does: the slots of a column that leaves are used again for
 * the one that enters on the other side.
 * <p>
 * 8 x 4 x 8 sections make a <i>region</i>, 256 consecutive slots. Sets of sections are bit masks, four longs per region:
 * section {@code s} is bit {@code s & 63} of long {@code s >> 6}.
 * <p>
 * The main thread writes. The visibility thread reads {@link #links}, {@link #built} and the coordinates; what it finds
 * while they change is thrown away ({@link #epoch}).
 */
public final class Grid {
	public static final int SECTIONS = 256, WORDS = 4;
	/** Links of a section one can look through from every face to every other. */
	public static final long OPEN = (1L << 36) - 1;

	/** Chunks around the camera; lowest section and number of sections of the world. */
	public final int distance, minY, height;
	/** Regions along x and z, along y, and together. */
	final int across, layers;
	public final int regions, slots;
	/** Coordinates of each region in regions; y counts from the bottom of the world. */
	final int[] regionX, regionY, regionZ;
	/** Six bits per face: which faces one can look out of when looking in there. Bits as in {@link Occlusion}. */
	final long[] links;
	/** Changes when a slot gets another section: a mesh made for the old one is thrown away. */
	final int[] stamp;

	/** The section's column and the eight around it are there: a mesh can be made. */
	final long[] ready;
	/** Has a mesh (maybe an empty one). */
	final long[] built;
	/** The mesh is missing or old. */
	final long[] dirty;
	/** The player did it: before anything else. */
	final long[] urgent;
	/** Being made right now. */
	final long[] working;
	/** Has something to draw. */
	final long[] content;
	/** Has block entities. */
	final long[] entities;
	/** Any bit of {@link #dirty} in this region since it was looked at. */
	final boolean[] regionDirty;

	/** Camera column; the grid holds the columns up to {@link #distance} from it. */
	int centerX, centerZ;
	private boolean placed;
	/** Counts moves and changes of the whole grid. */
	volatile int epoch;

	/** Told when a slot loses its section, and when a column comes into reach. */
	public interface Listener {
		void leaves(int slot);

		void enters(int x, int z);
	}

	public Grid(int distance, int minY, int height) {
		this.distance = distance;
		this.minY = minY;
		this.height = height;
		across = (2 * distance + 15) / 8;
		layers = (height + 3) / 4;
		regions = across * across * layers;
		slots = regions * SECTIONS;
		regionX = new int[regions];
		regionY = new int[regions];
		regionZ = new int[regions];
		links = new long[slots];
		stamp = new int[slots];
		int words = regions * WORDS;
		ready = new long[words];
		built = new long[words];
		dirty = new long[words];
		urgent = new long[words];
		working = new long[words];
		content = new long[words];
		entities = new long[words];
		regionDirty = new boolean[regions];
		for (int r = 0; r < regions; r++) {
			regionX[r] = regionZ[r] = Integer.MIN_VALUE / 2;
			regionY[r] = r / (across * across);
		}
	}

	/** Slot of a section, or -1 if it is out of reach. */
	public int slot(int x, int y, int z) {
		int yi = y - minY;
		if (yi < 0 || yi >= height || !holds(x, z)) return -1;
		return column(x, z) + (yi >> 2) * across * across * SECTIONS + ((yi & 3) << 6);
	}

	public boolean holds(int x, int z) {
		return placed && Math.abs(x - centerX) <= distance && Math.abs(z - centerZ) <= distance;
	}

	/** Slot of the lowest section of a column. */
	int column(int x, int z) {
		return (Math.floorMod(z >> 3, across) * across + Math.floorMod(x >> 3, across)) * SECTIONS + ((z & 7) << 3 | (x & 7));
	}

	/** Slot of the section {@code yi} above the bottom, for the slot of its column. */
	int up(int column, int yi) {
		return column + (yi >> 2) * across * across * SECTIONS + ((yi & 3) << 6);
	}

	public int x(int slot) {
		return (regionX[slot >> 8] << 3) + (slot & 7);
	}

	public int y(int slot) {
		return (regionY[slot >> 8] << 2) + ((slot >> 6) & 3) + minY;
	}

	public int z(int slot) {
		return (regionZ[slot >> 8] << 3) + ((slot >> 3) & 7);
	}

	static boolean has(long[] mask, int slot) {
		return (mask[slot >> 6] >>> slot & 1L) != 0;
	}

	static void set(long[] mask, int slot) {
		mask[slot >> 6] |= 1L << slot;
	}

	static void clear(long[] mask, int slot) {
		mask[slot >> 6] &= ~(1L << slot);
	}

	/** Moves the reach of the grid to the camera's column. */
	public void move(int cx, int cz, Listener listener) {
		if (placed && cx == centerX && cz == centerZ) return;
		boolean first = !placed;
		int ox = centerX, oz = centerZ;
		// leave: every column of the old square that is not in the new one
		if (!first) {
			for (int z = oz - distance; z <= oz + distance; z++) {
				boolean rowStays = Math.abs(z - cz) <= distance;
				for (int x = ox - distance; x <= ox + distance; x++) {
					if (rowStays && Math.abs(x - cx) <= distance) continue;
					forget(x, z, listener);
				}
			}
		}
		placed = true;
		centerX = cx;
		centerZ = cz;
		int bx = (cx - distance) >> 3, bz = (cz - distance) >> 3;
		for (int k = 0; k < across; k++) {
			int z = bz + Math.floorMod(k - bz, across);
			for (int i = 0; i < across; i++) {
				int x = bx + Math.floorMod(i - bx, across);
				for (int r = k * across + i; r < regions; r += across * across) {
					regionX[r] = x;
					regionZ[r] = z;
				}
			}
		}
		epoch++;
		for (int z = cz - distance; z <= cz + distance; z++) {
			boolean rowWas = !first && Math.abs(z - oz) <= distance;
			for (int x = cx - distance; x <= cx + distance; x++) {
				if (rowWas && Math.abs(x - ox) <= distance) continue;
				listener.enters(x, z);
			}
		}
	}

	private void forget(int x, int z, Listener listener) {
		int column = column(x, z);
		for (int y = 0; y < height; y++) {
			int s = up(column, y);
			listener.leaves(s);
			reset(s);
		}
	}

	/** Nothing is known about the section in this slot any more. */
	void reset(int s) {
		stamp[s]++;
		links[s] = 0;
		int w = s >> 6;
		long keep = ~(1L << s);
		ready[w] &= keep;
		built[w] &= keep;
		dirty[w] &= keep;
		urgent[w] &= keep;
		working[w] &= keep;
		content[w] &= keep;
		entities[w] &= keep;
	}

	/** Every section must be made again (and none may be shown until then if {@code drop}). */
	void clearAll(Listener listener) {
		for (int s = 0; s < slots; s++) {
			if ((s & 63) == 0 && (ready[s >> 6] | built[s >> 6] | working[s >> 6]) == 0) {
				s += 63;
				continue;
			}
			listener.leaves(s);
			reset(s);
		}
		Arrays.fill(regionDirty, false);
		epoch++;
	}

	/** The section must be made again. */
	public void touch(int slot, boolean byPlayer) {
		set(dirty, slot);
		if (byPlayer) set(urgent, slot);
		regionDirty[slot >> 8] = true;
	}

	/** Bytes the arrays take. */
	public long bytes() {
		return slots * 12L + regions * (7L * WORDS * 8 + 13);
	}
}
