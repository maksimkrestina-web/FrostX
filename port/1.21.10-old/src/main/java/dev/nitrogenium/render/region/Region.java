package dev.nitrogenium.render.region;

/** 8×4×8 sections (128×64×128 blocks) whose meshes share buffers and one uniform block. */
final class Region {
	static final int SIZE_X = 8, SIZE_Y = 4, SIZE_Z = 8;

	final long key;
	final int rx, ry, rz;
	final int originX, originY, originZ;
	final RegionArena[] arenas = new RegionArena[RegionRenderer.ARENA_LAYERS];

	/** Set when the world was left: the region's buffers are freed and late section closes only update bookkeeping. */
	boolean dead;

	/** Frame in which {@link #uniformIndex} was assigned. */
	int uniformFrame = -1;
	int uniformIndex;

	Region(long key, int rx, int ry, int rz) {
		this.key = key;
		this.rx = rx;
		this.ry = ry;
		this.rz = rz;
		this.originX = rx * SIZE_X * 16;
		this.originY = ry * SIZE_Y * 16;
		this.originZ = rz * SIZE_Z * 16;
	}

	static long key(int rx, int ry, int rz) {
		return ((long) (rx & 0x3FFFFF) << 42) | ((long) (rz & 0x3FFFFF) << 20) | (ry & 0xFFFFF);
	}

	boolean isEmpty() {
		for (RegionArena a : arenas) if (a != null) return false;
		return true;
	}

	/**
	 * Visible section ranges of one arena for the current frame (quads, arena-relative). Kept per arena,
	 * not per region layer: the ranges are offsets into that arena's buffer and nothing else.
	 */
	static final class DrawList {
		int frame = -1;
		int size;
		int[] sliceStart = new int[32];
		int[] sliceEnd = new int[32];
		int[] visStart = new int[32];
		int[] visEnd = new int[32];
		int[] uniform = new int[32];

		void add(int ss, int se, int vs, int ve, int u) {
			if (size == sliceStart.length) {
				int n = size * 2;
				sliceStart = java.util.Arrays.copyOf(sliceStart, n);
				sliceEnd = java.util.Arrays.copyOf(sliceEnd, n);
				visStart = java.util.Arrays.copyOf(visStart, n);
				visEnd = java.util.Arrays.copyOf(visEnd, n);
				uniform = java.util.Arrays.copyOf(uniform, n);
			}
			sliceStart[size] = ss;
			sliceEnd[size] = se;
			visStart[size] = vs;
			visEnd[size] = ve;
			uniform[size] = u;
			size++;
		}

		/** Insertion sort by arena offset (lists are short and usually almost sorted). */
		void sort() {
			for (int i = 1; i < size; i++) {
				int ss = sliceStart[i], se = sliceEnd[i], vs = visStart[i], ve = visEnd[i], u = uniform[i];
				int j = i - 1;
				while (j >= 0 && sliceStart[j] > ss) {
					sliceStart[j + 1] = sliceStart[j];
					sliceEnd[j + 1] = sliceEnd[j];
					visStart[j + 1] = visStart[j];
					visEnd[j + 1] = visEnd[j];
					uniform[j + 1] = uniform[j];
					j--;
				}
				sliceStart[j + 1] = ss;
				sliceEnd[j + 1] = se;
				visStart[j + 1] = vs;
				visEnd[j + 1] = ve;
				uniform[j + 1] = u;
			}
		}
	}
}
