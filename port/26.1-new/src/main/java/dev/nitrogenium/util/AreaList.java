package dev.nitrogenium.util;

import java.util.ArrayList;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.ScreenArea;

/**
 * List of GUI elements that knows roughly where they are. For every rectangle, text and icon the game asks
 * whether anything drawn before lies under it, by going through all of them. A 64-bit map of the screen
 * answers most of these questions with "no" at once.
 */
public final class AreaList<T> extends ArrayList<T> {
	private long cells;
	private int counted;

	public boolean intersects(ScreenRectangle area) {
		int n = size();
		for (; counted < n; counted++) {
			ScreenRectangle r = ((ScreenArea) get(counted)).bounds();
			if (r != null) cells |= cells(r);
		}
		if ((cells & cells(area)) == 0) return false;
		for (int i = n - 1; i >= 0; i--) {
			ScreenRectangle r = ((ScreenArea) get(i)).bounds();
			if (r != null && r.intersects(area)) return true;
		}
		return false;
	}

	/** The cells of an 8x8 grid a rectangle touches; everything outside the grid counts for its border. */
	static long cells(ScreenRectangle r) {
		int x0 = cell(r.left(), 6), x1 = cell(r.right(), 6), y0 = cell(r.top(), 5), y1 = cell(r.bottom(), 5);
		long row = (0xFFL >>> (7 - (x1 - x0))) << x0, m = 0;
		for (int y = y0; y <= y1; y++) m |= row << (y << 3);
		return m;
	}

	private static int cell(int v, int shift) {
		return Math.max(0, Math.min(7, v >> shift));
	}
}
