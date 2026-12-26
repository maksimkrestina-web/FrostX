package dev.nitrogenium.gui.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Shared placement and style for Nitrogenium's HUD panels: player-chosen position (set in the
 * panel editor), size and background opacity. Panels draw in their own coordinates starting at
 * (0, 0); {@link #begin} moves and scales them, {@link #end} restores the matrix.
 */
public final class HudLayout {
	public enum Panel { TELEMETRY, INFO, LOOK_AT, DURABILITY, EFFECTS, MINIMAP, COMPASS, PICKUPS, FLIGHT, KEYS }

	/** True while the panel editor is open: empty panels show sample content. */
	public static boolean editing;

	private static final int[][] RECTS = new int[Panel.values().length][4];
	private static final long[] SEEN = new long[Panel.values().length];
	private static long frame;

	private HudLayout() {
	}

	public static float scale() {
		return (float) NitrogeniumConfig.get().hudScale;
	}

	public static int scaled(int v) {
		return Math.round(v * scale());
	}

	/** Background colour with the player's opacity applied. */
	public static int bg(int argb) {
		int a = (argb >>> 24) & 0xFF;
		int na = (int) Math.round(Math.min(255, a / 0.7 * NitrogeniumConfig.get().hudOpacity));
		return (Math.max(0, Math.min(255, na)) << 24) | (argb & 0xFFFFFF);
	}

	public static int border(int argb) {
		double o = NitrogeniumConfig.get().hudOpacity;
		int a = (argb >>> 24) & 0xFF;
		return ((int) Math.round(a * Math.min(1.0, o / 0.7)) << 24) | (argb & 0xFFFFFF);
	}

	/** How far the panels that have no place of their own reach: down at the left edge, down at the right edge, up from the lower right corner. */
	private static int left, right, corner;

	/** Called once per HUD frame before the panels. */
	public static void newFrame() {
		frame++;
		left = right = corner = 4;
	}

	/** The next free height at the left or right edge, not above {@code wish}, for a panel that is {@code h} high on the screen. */
	public static int down(Panel panel, boolean atRight, int wish, int h) {
		int y = Math.max(atRight ? right : left, wish);
		if (isCustom(panel)) return y;
		if (atRight) right = y + h + 3;
		else left = y + h + 3;
		return y;
	}

	/** The same from the lower right corner upwards: how far from the bottom. The panel may be null. */
	public static int up(Panel panel, int wish, int h) {
		int y = Math.max(corner, wish);
		if (panel == null || !isCustom(panel)) corner = y + h + 3;
		return y;
	}

	/**
	 * Places a panel of unscaled size w×h. {@code defX}/{@code defY} is its automatic screen
	 * position for the scaled size. Returns {x, y} on screen and pushes the transform.
	 */
	public static int[] begin(GuiGraphics c, Panel panel, int defX, int defY, int w, int h) {
		float s = scale();
		int sw = c.guiWidth();
		int sh = c.guiHeight();
		int pw = Math.round(w * s);
		int ph = Math.round(h * s);
		double[] pos = NitrogeniumConfig.get().hudPositions[panel.ordinal()];
		int x = defX;
		int y = defY;
		if (pos[0] >= 0 && pos[1] >= 0) {
			x = (int) Math.round(pos[0] * Math.max(0, sw - pw));
			y = (int) Math.round(pos[1] * Math.max(0, sh - ph));
		}
		x = Math.max(0, Math.min(x, sw - pw));
		y = Math.max(0, Math.min(y, sh - ph));
		int[] r = RECTS[panel.ordinal()];
		r[0] = x;
		r[1] = y;
		r[2] = pw;
		r[3] = ph;
		SEEN[panel.ordinal()] = frame;
		Ui.push(c);
		layer += 250f;
		c.pose().translate(0f, 0f, layer);
		Ui.move(c, x, y);
		Ui.grow(c, s, s);
		return r; // x, y, width, height: shared per panel, read-only for callers (no array per frame)
	}

	/**
	 * This version looks at the depth of the interface: the game's own parts lie higher and higher, and an item stands 150 out of
	 * its panel. So all panels are above them, and each above the last one.
	 */
	private static float layer;

	public static void beginLayers(GuiGraphics c) {
		layer = 0f;
		c.pose().pushPose();
		c.pose().translate(0f, 0f, 4000f);
	}

	public static void endLayers(GuiGraphics c) {
		c.flush();
		c.pose().popPose();
	}

	public static void end(GuiGraphics c) {
		Ui.pop(c);
	}

	public static boolean isCustom(Panel panel) {
		return NitrogeniumConfig.get().hudPositions[panel.ordinal()][0] >= 0;
	}

	/** Screen rectangle {x, y, w, h} of a panel drawn in the last frame, or null. */
	public static int[] rect(Panel panel) {
		return frame - SEEN[panel.ordinal()] <= 1 ? RECTS[panel.ordinal()] : null;
	}

	/** Bottom edge of a top-anchored automatic panel overlapping the span [x0, x1), else 0. */
	public static int bottomOfTopPanel(Panel other, int x0, int x1) {
		int[] r = rect(other);
		if (r == null || isCustom(other)) return 0;
		boolean top = r[1] < 70;
		return top && x0 < r[0] + r[2] && x1 > r[0] ? r[1] + r[3] : 0;
	}
}
