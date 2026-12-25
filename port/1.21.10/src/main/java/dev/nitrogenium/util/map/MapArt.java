package dev.nitrogenium.util.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * Anti-aliased art for the maps, rasterised at the screen's real pixel density (GUI scale × HUD
 * scale) so edges stay smooth instead of stair-stepped GUI pixels:
 * <ul>
 * <li>the minimap frame: soft drop shadow and dark disc under the map, inner vignette, glass rim
 *     with a light top edge and a dark hairline above it;</li>
 * <li>sprites: navigation arrow, dots with shadows, waypoint diamonds, compass badges. White
 *     sprites are tinted when drawn.</li>
 * </ul>
 * Everything is rebuilt only when the size, density or HUD opacity changes.
 */
final class MapArt {
	static final ResourceLocation FRAME = ResourceLocation.fromNamespaceAndPath(Nitrogenium.MOD_ID, "minimap_frame");
	static final ResourceLocation SPRITES = ResourceLocation.fromNamespaceAndPath(Nitrogenium.MOD_ID, "map_sprites");

	// sprite cells, in GUI pixels: {x, size}
	static final int[] ARROW = {0, 13}, DOT = {13, 4}, DOT_SHADOW = {17, 7}, PIN = {24, 8}, PIN_SHADOW = {32, 10}, BADGE = {42, 9};
	private static final int ATLAS_W = 51, ATLAS_H = 13;

	private static DynamicTexture frameTex, spriteTex;
	private static int frameBox = -1, frameS, frameBg, frameW, frameH;
	private static int spriteS = -1;
	private static boolean failed;

	private MapArt() {
	}

	/** Physical pixels per GUI pixel for HUD drawing (1..4). */
	static int density(Minecraft client, boolean hud) {
		double gui = client.getWindow().getGuiScale();
		double k = gui * (hud ? HudLayout.scale() : 1.0);
		return (int) Math.max(1, Math.min(4, Math.ceil(k - 0.01)));
	}

	// ---------------------------------------------------------------- sprites

	static boolean sprites(Minecraft client, int s) {
		if (failed) return false;
		if (spriteTex != null && s == spriteS) return true;
		try {
			int w = ATLAS_W * s, h = ATLAS_H * s;
			DynamicTexture tex = new DynamicTexture(() -> "nitrogenium map sprites", w, h, false);
			NativeImage img = tex.getPixels();
			if (img == null) return false;
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) img.setPixel(x, y, spritePixel((x + 0.5f) / s, (y + 0.5f) / s, 1f / s));
			}
			tex.upload();
			client.getTextureManager().register(SPRITES, tex);
			spriteTex = tex;
			spriteS = s;
			return true;
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.warn("[Nitrogenium] Map sprites unavailable", t);
			dev.nitrogenium.core.Faults.report("minimap");
			return false;
		}
	}

	/** Draws a sprite cell with its top-left at (x, y) GUI pixels, tinted by {@code color}. */
	static void sprite(GuiGraphics c, int[] cell, int x, int y, int color) {
		int s = spriteS;
		c.blit(RenderPipelines.GUI_TEXTURED, SPRITES, x, y, cell[0] * s, 0f, cell[1], cell[1],
				cell[1] * s, cell[1] * s, ATLAS_W * s, ATLAS_H * s, color);
	}

	/** Same, centred on (x, y). */
	static void spriteCentered(GuiGraphics c, int[] cell, int x, int y, int color) {
		sprite(c, cell, x - cell[1] / 2, y - cell[1] / 2, color);
	}

	private static int spritePixel(float x, float y, float px) {
		if (x < DOT[0]) return arrow(x - ARROW[1] / 2f, y - ARROW[1] / 2f, px);
		if (x < DOT_SHADOW[0]) return circle(x - DOT[0] - DOT[1] / 2f, y - DOT[1] / 2f, 1.55f, px, 0xFFFFFFFF);
		if (x < PIN[0]) return soft(circleSd(x - DOT_SHADOW[0] - DOT_SHADOW[1] / 2f, y - DOT_SHADOW[1] / 2f, 2.3f), 1.2f, 0xC0000000);
		if (x < PIN_SHADOW[0]) return cover(diamondSd(x - PIN[0] - PIN[1] / 2f, y - PIN[1] / 2f, 3.0f), px, 0xFFFFFFFF);
		if (x < BADGE[0]) return soft(diamondSd(x - PIN_SHADOW[0] - PIN_SHADOW[1] / 2f, y - PIN_SHADOW[1] / 2f, 3.9f), 1.1f, 0xD0000000);
		return circle(x - BADGE[0] - BADGE[1] / 2f, y - BADGE[1] / 2f, 4.2f, px, 0xFFFFFFFF);
	}

	/** Navigation arrow: dark outline, ice-white body with a cooler lower half. */
	private static int arrow(float x, float y, float px) {
		float sd = arrowSd(x, y);
		int out = cover(sd - 0.8f, px, 0xF0050A12);
		float t = Math.max(0f, Math.min(1f, (y + 5f) / 10f));
		int body = 0xFF000000 | MapPainter.mix(0xFFFFFF, dev.nitrogenium.gui.cryo.CryoTheme.ICE & 0xFFFFFF, t * 0.85f);
		// fold line down the middle: right half a little darker, reads as 3D
		if (x > 0.05f) body = 0xFF000000 | MapPainter.mix(body & 0xFFFFFF, 0x38BDF8, 0.35f);
		return over(out, cover(sd, px, body));
	}

	private static float arrowSd(float x, float y) {
		float[] vx = {0f, 4.6f, 0f, -4.6f}, vy = {-5.6f, 5.0f, 2.4f, 5.0f};
		float d = Float.MAX_VALUE;
		boolean inside = false;
		for (int i = 0, j = 3; i < 4; j = i++) {
			float ax = vx[j], ay = vy[j], bx = vx[i], by = vy[i];
			float ex = bx - ax, ey = by - ay, wx = x - ax, wy = y - ay;
			float t = Math.max(0f, Math.min(1f, (wx * ex + wy * ey) / (ex * ex + ey * ey)));
			float dx = wx - ex * t, dy = wy - ey * t;
			d = Math.min(d, dx * dx + dy * dy);
			if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) inside = !inside;
		}
		d = (float) Math.sqrt(d);
		return inside ? -d : d;
	}

	private static float circleSd(float x, float y, float r) {
		return (float) Math.sqrt(x * x + y * y) - r;
	}

	private static float diamondSd(float x, float y, float r) {
		return (Math.abs(x) + Math.abs(y) - r) * 0.7071f;
	}

	private static int circle(float x, float y, float r, float px, int color) {
		return cover(circleSd(x, y, r), px, color);
	}

	/** Colour with coverage from a signed distance (GUI px), one physical pixel of anti-aliasing. */
	private static int cover(float sd, float px, int color) {
		float a = Math.max(0f, Math.min(1f, 0.5f - sd / px));
		return a <= 0f ? 0 : alpha(color, a);
	}

	/** Soft shadow: fades over {@code width} GUI px outside the shape. */
	private static int soft(float sd, float width, int color) {
		float a = Math.max(0f, Math.min(1f, 1f - sd / width));
		a = a * a * (3f - 2f * a);
		return a <= 0f ? 0 : alpha(color, a);
	}

	// ---------------------------------------------------------------- minimap frame

	/**
	 * Frame for a minimap of {@code size} GUI px with {@code pad} around it. Left half of the
	 * texture: layer under the map; right half: layer over it.
	 */
	static boolean frame(Minecraft client, int size, int pad, int s, int bg) {
		if (failed) return false;
		int box = size + 2 * pad;
		if (frameTex != null && box == frameBox && s == frameS && bg == frameBg) return true;
		try {
			int b = box * s;
			DynamicTexture tex = new DynamicTexture(() -> "nitrogenium minimap frame", b * 2, b, false);
			NativeImage img = tex.getPixels();
			if (img == null) return false;
			float c = (pad + size / 2f) * s, r = size / 2f * s, one = s;
			for (int y = 0; y < b; y++) {
				for (int x = 0; x < b; x++) {
					float fx = x + 0.5f - c, fy = y + 0.5f - c;
					float d = (float) Math.sqrt(fx * fx + fy * fy);
					// under: drop shadow (slightly lower), then the dark disc
					float sy = fy - 1.5f * one;
					float ds = (float) Math.sqrt(fx * fx + sy * sy);
					float sh = 1f - smooth(r - 2f * one, r + 4.5f * one, ds);
					int under = alpha(0xFF000000, 0.5f * sh);
					under = over(under, alpha(bg, aa(r + 0.6f * one - d)));
					img.setPixel(x, y, under);
					// over: inner vignette, inner highlight, glass rim with a light top, dark hairline outside
					int top = 0;
					if (d < r) {
						float v = smooth(r * 0.7f, r, d);
						top = alpha(0xFF050A12, 0.42f * v * v);
					}
					top = over(top, alpha(0xFFFFFFFF, 0.14f * band(d, r - 2.1f * one, r - 1.2f * one)));
					float t = Math.max(0f, Math.min(1f, (fy / r + 1f) * 0.5f));
					int rim = 0xFF000000 | MapPainter.mix(0xE0F7FF, 0x2C7FB8, t);
					top = over(top, alpha(rim, band(d, r - 1.2f * one, r + 0.9f * one)));
					top = over(top, alpha(0xFF02060C, 0.7f * band(d, r + 0.9f * one, r + 1.8f * one)));
					img.setPixel(b + x, y, top);
				}
			}
			tex.upload();
			client.getTextureManager().register(FRAME, tex);
			frameTex = tex;
			frameBox = box;
			frameS = s;
			frameBg = bg;
			frameW = b * 2;
			frameH = b;
			return true;
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.warn("[Nitrogenium] Minimap frame unavailable", t);
			dev.nitrogenium.core.Faults.report("minimap");
			return false;
		}
	}

	static void drawFrame(GuiGraphics c, boolean overLayer) {
		int box = frameBox, b = box * frameS;
		c.blit(RenderPipelines.GUI_TEXTURED, FRAME, 0, 0, overLayer ? b : 0f, 0f, box, box, b, b, frameW, frameH);
	}

	// ---------------------------------------------------------------- helpers

	private static float aa(float insideDist) {
		return Math.max(0f, Math.min(1f, insideDist + 0.5f));
	}

	/** Coverage of the ring between radii a and b at distance d, anti-aliased. */
	private static float band(float d, float a, float b) {
		return Math.max(0f, Math.min(aa(d - a), aa(b - d)));
	}

	private static float smooth(float a, float b, float x) {
		float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
		return t * t * (3f - 2f * t);
	}

	private static int alpha(int argb, float k) {
		int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, k)));
		return a == 0 ? 0 : (a << 24) | (argb & 0xFFFFFF);
	}

	/** Straight-alpha "source over destination". */
	static int over(int dst, int src) {
		int sa = src >>> 24;
		if (sa == 0) return dst;
		int da = dst >>> 24;
		if (sa == 255 || da == 0) return src;
		float a = sa / 255f;
		float b = da / 255f * (1f - a);
		float oa = a + b;
		int r = Math.round((((src >> 16) & 0xFF) * a + ((dst >> 16) & 0xFF) * b) / oa);
		int g = Math.round((((src >> 8) & 0xFF) * a + ((dst >> 8) & 0xFF) * b) / oa);
		int bl = Math.round(((src & 0xFF) * a + (dst & 0xFF) * b) / oa);
		int al = Math.min(255, Math.round(oa * 255f));
		return (al << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, bl);
	}
}
