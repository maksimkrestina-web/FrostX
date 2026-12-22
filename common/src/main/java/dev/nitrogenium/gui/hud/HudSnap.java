package dev.nitrogenium.gui.hud;

/**
 * Snapping for the panel editor, in GUI pixels. A dragged panel's left edge, centre and right edge
 * (and top, middle, bottom) are pulled to the nearest target within {@link #THRESHOLD}: the screen
 * edges and centre, the edges and centres of the other panels, and, with the grid on, the grid
 * lines. The result is always inside the screen. Pure arithmetic, no game state.
 */
public final class HudSnap {
	public static final int THRESHOLD = 5;
	public static final int GRID = 8;

	/** Result of one axis: the snapped position and the guide line it snapped to (-1 = none). */
	public static final class Axis {
		public int pos;
		public int guide = -1;
	}

	private HudSnap() {
	}

	/**
	 * Snaps one axis.
	 *
	 * @param pos     wanted start (left or top) of the panel
	 * @param size    panel size on this axis
	 * @param screen  screen size on this axis
	 * @param others  start/size pairs of the other panels on this axis
	 * @param grid    snap to the grid as well
	 */
	public static void snap(Axis out, int pos, int size, int screen, int[] others, int otherCount, boolean grid) {
		int maxPos = Math.max(0, screen - size);
		pos = Math.max(0, Math.min(maxPos, pos));
		int best = THRESHOLD + 1;
		int bestPos = pos;
		int guide = -1;
		// screen edges and centre
		int[] own = {0, size / 2, size};
		int[] screenLines = {0, screen / 2, screen};
		for (int line : screenLines) {
			for (int o : own) {
				int d = Math.abs(pos + o - line);
				if (d < best) {
					best = d;
					bestPos = line - o;
					guide = line;
				}
			}
		}
		// other panels' edges and centres
		for (int i = 0; i < otherCount; i++) {
			int s = others[i * 2], z = others[i * 2 + 1];
			int[] lines = {s, s + z / 2, s + z};
			for (int line : lines) {
				for (int o : own) {
					int d = Math.abs(pos + o - line);
					if (d < best) {
						best = d;
						bestPos = line - o;
						guide = line;
					}
				}
			}
		}
		if (guide < 0 && grid) {
			int g = Math.round(pos / (float) GRID) * GRID;
			if (Math.abs(g - pos) <= GRID / 2) bestPos = g;
		}
		out.pos = Math.max(0, Math.min(maxPos, bestPos));
		out.guide = guide;
	}
}
