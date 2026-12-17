package dev.nitrogenium.gui.cryo;

import net.minecraft.client.gui.DrawContext;

/**
 * "CryoGlass" palette and drawing primitives. Everything is drawn with {@link DrawContext#fill}
 * and {@link DrawContext#fillGradient}, so it looks identical on every GL translator.
 */
public final class CryoTheme {
	public static final int OBSIDIAN = 0xD90B1017;
	public static final int PANEL = 0xE6121923;
	public static final int PANEL_RAISED = 0xF0182230;
	public static final int BORDER = 0x6638BDF8;
	public static final int BORDER_HI = 0xFF7DD3FC;
	public static final int SLATE = 0xFF334155;
	public static final int SLATE_DARK = 0xFF1E293B;
	public static final int CYAN = 0xFF0EA5E9;
	public static final int ICE = 0xFF7DD3FC;
	public static final int TEXT = 0xFFE2E8F0;
	public static final int TEXT_DIM = 0xFF94A3B8;
	public static final int TEXT_MUTED = 0xFF64748B;
	public static final int EMERALD = 0xFF10B981;
	public static final int LIME = 0xFF84CC16;
	public static final int AMBER = 0xFFF59E0B;
	public static final int VIOLET = 0xFFA78BFA;
	public static final int ROSE = 0xFFF43F5E;
	public static final int YELLOW = 0xFFFACC15;

	private CryoTheme() {
	}

	// ---- math ---------------------------------------------------------------------------------

	/** Frame-rate independent exponential approach towards {@code target}. */
	public static float approach(float current, float target, float speed, float dt) {
		float k = 1f - (float) Math.exp(-speed * dt);
		float next = current + (target - current) * k;
		return Math.abs(target - next) < 0.001f ? target : next;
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

	// ---- shapes -------------------------------------------------------------------------------

	/** Rectangle with 1px clipped corners (reads as rounded at GUI scale). */
	public static void rounded(DrawContext c, int x, int y, int w, int h, int color) {
		if (w <= 2 || h <= 2) {
			c.fill(x, y, x + w, y + h, color);
			return;
		}
		c.fill(x + 1, y, x + w - 1, y + h, color);
		c.fill(x, y + 1, x + 1, y + h - 1, color);
		c.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	/** 1px outline following the rounded shape. */
	public static void outline(DrawContext c, int x, int y, int w, int h, int color) {
		c.fill(x + 1, y, x + w - 1, y + 1, color);
		c.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
		c.fill(x, y + 1, x + 1, y + h - 1, color);
		c.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
	}

	/** Frosted panel: translucent body, faint top sheen, ice border. */
	public static void glass(DrawContext c, int x, int y, int w, int h, int fill, int border) {
		rounded(c, x, y, w, h, fill);
		c.fillGradient(x + 1, y + 1, x + w - 1, y + Math.min(h - 1, 10), 0x14FFFFFF, 0x00FFFFFF);
		outline(c, x, y, w, h, border);
	}

	/** Pill: fully rounded ends approximated with 2px steps. */
	public static void pill(DrawContext c, int x, int y, int w, int h, int color) {
		if (h < 6 || w < 6) {
			rounded(c, x, y, w, h, color);
			return;
		}
		c.fill(x + 2, y, x + w - 2, y + h, color);
		c.fill(x + 1, y + 1, x + 2, y + h - 1, color);
		c.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, color);
		c.fill(x, y + 2, x + 1, y + h - 2, color);
		c.fill(x + w - 1, y + 2, x + w, y + h - 2, color);
	}

	/** Soft square glow behind a point (used for slider thumbs). */
	public static void glow(DrawContext c, int cx, int cy, int radius, int color) {
		for (int r = radius; r > 0; r--) {
			int a = (int) (((color >>> 24) & 0xFF) * (1f - r / (float) (radius + 1)) * 0.35f);
			rounded(c, cx - r, cy - r, r * 2, r * 2, alpha(color, a));
		}
	}
}
