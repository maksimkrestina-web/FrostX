package dev.nitrogenium.bench;

/**
 * A straight line over land nobody has seen yet, so that every flight meets the same work: chunks
 * have to be generated, sent, built and uploaded. {@code x, z} is the start, {@code dx, dz} the direction.
 */
record Lane(int x, int z, int dx, int dz) {
	private static final int REGION = 512;

	/** Whether the world already has a file for this region of 32x32 chunks. */
	interface Known {
		boolean region(int rx, int rz);
	}

	/**
	 * The nearest free lane that starts straight north, south, east or west of a place.
	 *
	 * @param length how far the flight goes, in blocks
	 * @param margin how far to every side chunks are loaded
	 * @return null when nothing within {@code steps} regions is free
	 */
	static Lane find(int x, int z, int length, int margin, int steps, Known known) {
		int[][] dirs = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
		for (int k = 0; k < steps; k++) {
			for (int[] d : dirs) {
				Lane lane = new Lane(x + d[0] * k * REGION, z + d[1] * k * REGION, d[0], d[1]);
				if (lane.free(length, margin, known)) return lane;
			}
		}
		return null;
	}

	private boolean free(int length, int margin, Known known) {
		int ex = x + dx * length, ez = z + dz * length;
		int x1 = Math.floorDiv(Math.max(x, ex) + margin, REGION), z1 = Math.floorDiv(Math.max(z, ez) + margin, REGION);
		for (int rx = Math.floorDiv(Math.min(x, ex) - margin, REGION); rx <= x1; rx++) {
			for (int rz = Math.floorDiv(Math.min(z, ez) - margin, REGION); rz <= z1; rz++) if (known.region(rx, rz)) return false;
		}
		return true;
	}

	/** Yaw of the flight direction in Minecraft's sense: 0 = +z, 90 = -x. */
	float yaw() {
		return dx > 0 ? -90 : dx < 0 ? 90 : dz > 0 ? 0 : 180;
	}
}
