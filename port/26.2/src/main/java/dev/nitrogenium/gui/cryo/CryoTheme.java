package dev.nitrogenium.gui.cryo;

import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Cryo palette, spacing and drawing primitives. Everything is drawn with {@link GuiGraphicsExtractor#fill}
 * and {@link GuiGraphicsExtractor#fillGradient}, so it looks identical on every GL translator.
 * <p>
 * Rules the primitives enforce: flat frosted surfaces with 1px borders and 1px clipped corners
 * (no capsule shapes, no glow halos), one accent per category, state shown by border and fill
 * brightness (hover, pressed/active, keyboard focus, disabled), and text colours that keep at least
 * 4.5:1 contrast on {@link #PANEL} for every readable level; only disabled text sits lower.
 */
public final class CryoTheme {
	// ---- surfaces -----------------------------------------------------------------------------
	public static int OBSIDIAN = 0xD90B1017;
	public static int PANEL = 0xE6121923;
	public static int PANEL_RAISED = 0xF0182230;
	public static int PANEL_HOVER = 0xF01B2738;
	public static int FIELD = 0xFF0F1620;
	public static int BORDER = 0x6638BDF8;
	public static int BORDER_SOFT = 0x331E293B;
	public static int BORDER_HI = 0xFF7DD3FC;
	public static int SLATE = 0xFF334155;
	public static int SLATE_DARK = 0xFF1E293B;

	// ---- accents ------------------------------------------------------------------------------
	public static int CYAN = 0xFF0EA5E9;
	public static int CYAN_DEEP = 0xFF0369A1;
	public static int ICE = 0xFF7DD3FC;
	public static final int EMERALD = 0xFF10B981;
	public static final int LIME = 0xFF84CC16;
	public static final int AMBER = 0xFFF59E0B;
	public static final int VIOLET = 0xFFA78BFA;
	public static final int ROSE = 0xFFF43F5E;
	public static final int YELLOW = 0xFFFACC15;

	// ---- text (contrast on PANEL: TEXT 14.3:1, TEXT_DIM 6.9:1, TEXT_MUTED 5.2:1, disabled 2.9:1) -
	public static final int TEXT = 0xFFE2E8F0;
	public static final int TEXT_DIM = 0xFF94A3B8;
	public static final int TEXT_MUTED = 0xFF7E8CA3;
	public static final int TEXT_DISABLED = 0xFF56627A;
	/** Text on an accent-filled surface (selected chip, primary button). */
	public static final int TEXT_ON_ACCENT = 0xFF06121C;

	// ---- spacing (GUI pixels) -----------------------------------------------------------------
	public static final int S1 = 2, S2 = 4, S3 = 6, S4 = 8;
	/** Height of one line of the vanilla font including spacing. */
	public static final int LINE = 10;

	// ---- motion -------------------------------------------------------------------------------
	/** Approach speeds (1/s) for {@link #approach}: hover feedback, state changes, layout. */
	public static final float FAST = 18f, NORMAL = 12f, SLOW = 7f;

	private CryoTheme() {
	}

	/** The menus and panels of the mod in other colours. */
	public static void colours(dev.nitrogenium.gui.theme.Palette p) {
		boolean ice = p == dev.nitrogenium.gui.theme.Palette.ICE;
		int b = p.base, a = p.accent;
		OBSIDIAN = 0xD9000000 | b;
		PANEL = 0xE6000000 | (ice ? 0x121923 : lerpColor(b, 0x3a4657, 0.16f) & 0xffffff);
		PANEL_RAISED = 0xF0000000 | (ice ? 0x182230 : lerpColor(b, 0x4a5a70, 0.22f) & 0xffffff);
		PANEL_HOVER = 0xF0000000 | (ice ? 0x1B2738 : lerpColor(b, 0x54667f, 0.27f) & 0xffffff);
		FIELD = 0xFF000000 | (ice ? 0x0F1620 : lerpColor(b, 0x3a4657, 0.09f) & 0xffffff);
		BORDER = 0x66000000 | a;
		BORDER_HI = ICE = 0xFF000000 | p.bright;
		CYAN = ice ? 0xFF0EA5E9 : 0xFF000000 | a;
		CYAN_DEEP = ice ? 0xFF0369A1 : lerpColor(0xFF000000 | a, 0xFF000000 | b, 0.42f);
	}

	// ---- math ---------------------------------------------------------------------------------

	/** Frame-rate independent exponential approach towards {@code target}. */
	public static float approach(float current, float target, float speed, float dt) {
		float k = 1f - (float) Math.exp(-speed * dt);
		float next = current + (target - current) * k;
		return Math.abs(target - next) < 0.001f ? target : next;
	}

	/** Seconds since the previous call recorded in {@code last[0]}, clamped for pauses (0 on the first call). */
	public static float frameDelta(long[] last) {
		long now = System.nanoTime();
		float dt = last[0] == 0L ? 0f : Math.min(0.1f, (now - last[0]) / 1e9f);
		last[0] = now;
		return dt;
	}

	public static float easeOutCubic(float t) {
		float u = 1f - Math.max(0f, Math.min(1f, t));
		return 1f - u * u * u;
	}

	public static int lerpColor(int a, int b, float t) {
		t = Math.max(0f, Math.min(1f, t));
		int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
		int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
		return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
				| ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
	}

	public static int withAlpha(int color, float alpha) {
		int a = (int) (Math.max(0f, Math.min(1f, alpha)) * 255f);
		return (a << 24) | (color & 0x00FFFFFF);
	}

	public static int alpha(int color, int a) {
		return (Math.max(0, Math.min(255, a)) << 24) | (color & 0x00FFFFFF);
	}

	/** Multiplies the colour's own alpha by {@code k}. */
	public static int fade(int color, float k) {
		int a = (int) (((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, k)));
		return (a << 24) | (color & 0x00FFFFFF);
	}

	// ---- text ---------------------------------------------------------------------------------

	/** Trims to the width, ending with an ellipsis when something was cut. Never wider than {@code w}. */
	public static String fit(Font tr, String s, int w) {
		if (w <= 0) return "";
		if (tr.width(s) <= w) return s;
		int ell = tr.width("…");
		if (w <= ell) return "";
		return tr.plainSubstrByWidth(s, w - ell).stripTrailing() + "…";
	}

	// ---- shapes -------------------------------------------------------------------------------

	/** Rectangle with 1px clipped corners (reads as slightly rounded at GUI scale). */
	public static void rounded(GuiGraphicsExtractor c, int x, int y, int w, int h, int color) {
		if (w <= 2 || h <= 2) {
			c.fill(x, y, x + w, y + h, color);
			return;
		}
		c.fill(x + 1, y, x + w - 1, y + h, color);
		c.fill(x, y + 1, x + 1, y + h - 1, color);
		c.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	/** 1px outline following the rounded shape. */
	public static void outline(GuiGraphicsExtractor c, int x, int y, int w, int h, int color) {
		c.fill(x + 1, y, x + w - 1, y + 1, color);
		c.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
		c.fill(x, y + 1, x + 1, y + h - 1, color);
		c.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	/** Frosted panel: translucent body, faint top sheen, border. */
	public static void glass(GuiGraphicsExtractor c, int x, int y, int w, int h, int fill, int border) {
		rounded(c, x, y, w, h, fill);
		if (h > 4) c.fillGradient(x + 1, y + 1, x + w - 1, y + Math.min(h - 1, 10), 0x10FFFFFF, 0x00FFFFFF);
		outline(c, x, y, w, h, border);
	}

	/**
	 * Small flat label (status tag, badge, chip): tinted rectangle with clipped corners and a 1px
	 * border in the same hue. Replaces the old capsule "pill".
	 */
	public static void tag(GuiGraphicsExtractor c, int x, int y, int w, int h, int color) {
		rounded(c, x, y, w, h, color);
	}

	/** Tag with a border in the accent colour, for states that need to stand out (selected, warning). */
	public static void tag(GuiGraphicsExtractor c, int x, int y, int w, int h, int fill, int border) {
		rounded(c, x, y, w, h, fill);
		outline(c, x, y, w, h, border);
	}

	/**
	 * Keyboard focus ring: 1px ice outline one pixel outside the element, with a dark gap so it reads
	 * on light and dark content alike.
	 */
	public static void focusRing(GuiGraphicsExtractor c, int x, int y, int w, int h, float k) {
		if (k <= 0.01f) return;
		outline(c, x - 1, y - 1, w + 2, h + 2, fade(0xCC06121C, k));
		outline(c, x - 2, y - 2, w + 4, h + 4, fade(BORDER_HI, k));
	}

	/**
	 * Segmented level meter (impact, load): {@code segments} blocks, the first {@code level} lit.
	 * Returns the width drawn.
	 */
	public static int meter(GuiGraphicsExtractor c, int x, int y, int segments, int level, int color) {
		int w = 4, gap = 1, h = 5;
		for (int i = 0; i < segments; i++) {
			int sx = x + i * (w + gap);
			c.fill(sx, y, sx + w, y + h, i < level ? color : SLATE_DARK);
		}
		return segments * (w + gap) - gap;
	}

	/** Dashed 1px horizontal line (alignment guides). */
	public static void dashedH(GuiGraphicsExtractor c, int x0, int x1, int y, int color) {
		for (int x = x0; x < x1; x += 6) c.fill(x, y, Math.min(x1, x + 3), y + 1, color);
	}

	/** Dashed 1px vertical line (alignment guides). */
	public static void dashedV(GuiGraphicsExtractor c, int x, int y0, int y1, int color) {
		for (int y = y0; y < y1; y += 6) c.fill(x, y, x + 1, Math.min(y1, y + 3), color);
	}

	/**
	 * Tooltip box near (ax, ay), kept inside the screen: below-right of the anchor, flipped when it
	 * would leave the window. Lines are pre-wrapped by the caller.
	 */
	public static void tooltip(GuiGraphicsExtractor c, Font tr, java.util.List<net.minecraft.util.FormattedCharSequence> lines,
			int ax, int ay, int screenW, int screenH, float alpha) {
		if (lines.isEmpty() || alpha <= 0.02f) return;
		int w = 0;
		for (net.minecraft.util.FormattedCharSequence l : lines) w = Math.max(w, tr.width(l));
		w += S4;
		int h = lines.size() * LINE + S3 - 2;
		int x = ax + S2;
		int y = ay + S3 + 4;
		if (x + w > screenW - S1) x = Math.max(S1, ax - w - S2);
		if (y + h > screenH - S1) y = Math.max(S1, ay - h - S2);
		glass(c, x, y, w, h, fade(0xF20B1017, alpha), fade(BORDER_HI, alpha * 0.8f));
		int ty = y + S2 - 1;
		for (net.minecraft.util.FormattedCharSequence l : lines) {
			Ui.text(c, tr, l, x + S2, ty, fade(TEXT, alpha), false);
			ty += LINE;
		}
	}
}
