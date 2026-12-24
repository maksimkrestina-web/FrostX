package dev.nitrogenium.render.terrain;

/**
 * Per-section quad ranges grouped by facing direction, produced when a section mesh is built.
 * Quads are stored in {@link #ORDER}; {@code start[g]}/{@code count[g]} are in quads.
 */
public final class FaceRanges {
	public static final int NEG_Y = 0, NEG_Z = 1, NEG_X = 2, UNASSIGNED = 3, POS_Y = 4, POS_X = 5, POS_Z = 6;
	public static final int GROUPS = 7;

	public final int originX, originY, originZ;
	public final int[] start = new int[GROUPS];
	public final int[] count = new int[GROUPS];
	public final int totalQuads;

	public FaceRanges(int originX, int originY, int originZ, int[] counts) {
		this.originX = originX;
		this.originY = originY;
		this.originZ = originZ;
		int s = 0;
		for (int g = 0; g < GROUPS; g++) {
			start[g] = s;
			count[g] = counts[g];
			s += counts[g];
		}
		this.totalQuads = s;
	}
}
