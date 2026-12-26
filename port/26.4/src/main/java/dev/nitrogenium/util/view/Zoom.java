package dev.nitrogenium.util.view;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * A spyglass without one: the view narrows while the key is held, the wheel brings it nearer. Eases in and out like a lens, the mouse
 * slows down with it by just as much as the picture grows, and below the crosshair stands how far away is what one sees, also in
 * the far land.
 */
public final class Zoom {
	public static final double LEAST = 1.5, MOST = 50;
	private static boolean wanted;
	/** Logarithm of the magnification and how fast it changes: a spring that does not swing over. */
	private static double at, speed;
	private static double level = Double.NaN, configured = Double.NaN;
	private static long last;
	/** Degrees the player sees without it. */
	private static float usual = 70f;
	private static boolean smoothed, smoothBefore;

	private static float shown;
	private static String text = "", away = "";
	private static double written;
	private static long measured;

	private Zoom() {
	}

	/** Render thread, every frame. */
	static void update(Minecraft client, boolean want) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (Double.isNaN(level) || cfg.zoomLevel != configured) level = configured = cfg.zoomLevel;
		// begins as set, or where the wheel left it
		if (want && !wanted && !cfg.zoomRemember) level = cfg.zoomLevel;
		wanted = want;
		if (cfg.zoomCinematic && want != smoothed) {
			if (want) smoothBefore = client.options.smoothCamera;
			client.options.smoothCamera = want || smoothBefore;
			smoothed = want;
		}
		long now = System.nanoTime();
		double dt = last == 0 ? 0.016 : Math.min(0.1, (now - last) / 1e9), goal = want ? Math.log(level) : 0;
		last = now;
		if (!cfg.zoomSmooth) {
			at = goal;
			speed = 0;
			return;
		}
		double k = want ? 17 : 22, off = at - goal, e = Math.exp(-k * dt), s = (speed + k * off) * dt;
		at = goal + (off + s) * e;
		speed = (speed - k * s) * e;
		if (Math.abs(at - goal) < 0.0005 && Math.abs(speed) < 0.01) {
			at = goal;
			speed = 0;
		}
	}

	/** Leaving the world. */
	public static void reset() {
		wanted = false;
		at = speed = 0;
		level = Double.NaN;
		last = 0;
		shown = 0f;
	}

	public static boolean isZooming() {
		return wanted;
	}

	/** What the field of view is divided by. */
	public static double factor() {
		return at == 0 ? 1 : Math.exp(at);
	}

	public static float applyToFov(float fov) {
		if (fov > 1f && fov < 179f) usual = fov;
		return at > 0.0001 ? (float) (fov / factor()) : fov;
	}

	/** The crosshair moves over the same part of the picture for the same movement of the hand. */
	public static double sensitivityScale() {
		if (at <= 0.0001 || !NitrogeniumConfig.get().zoomReduceSensitivity) return 1;
		double half = Math.toRadians(usual) / 2;
		return Math.max(0.01, Math.min(1, Math.tan(half / factor()) / Math.tan(half)));
	}

	/** The hand is back the moment the key is let go. */
	public static boolean hideHand() {
		return wanted && at > 0.01 && NitrogeniumConfig.get().zoomHideHand;
	}

	/** The wheel; true if it was meant for this. */
	public static boolean onScroll(double amount) {
		if (!wanted || !NitrogeniumConfig.get().zoomScroll || amount == 0) return false;
		level = Math.max(LEAST, Math.min(MOST, level * (amount > 0 ? 1.22 : 1 / 1.22)));
		return true;
	}

	// ---------------------------------------------------------------- what stands below the crosshair

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		boolean range = NitrogeniumConfig.get().zoomRange;
		shown = CryoTheme.approach(shown, wanted && at > 0.05 && client.gui.screen() == null ? 1f : 0f, 12f, 0.016f);
		if (shown < 0.04f) return;
		double f = Math.round(factor() * 10) / 10.0;
		if (f != written) {
			written = f;
			text = String.format(Locale.ROOT, "%.1f\u00d7", f);
		}
		long now = System.currentTimeMillis();
		if (range && now - measured > 120) {
			measured = now;
			int d = measure(client);
			away = d < 0 ? "" : d < 1000 ? I18n.get("nitrogenium.info.blocks", d) : I18n.get("nitrogenium.info.kilo", String.format(Locale.ROOT, "%.1f", d / 1000f));
		}
		int tw = client.font.width(text), aw = range && !away.isEmpty() ? client.font.width(away) + 8 : 0, w = 13 + tw + aw + 10, x = (c.guiWidth() - w) / 2, y = c.guiHeight() / 2 + 18;
		CryoTheme.glass(c, x, y, w, 15, CryoTheme.fade(HudLayout.bg(0x9C000000 | Theme.base()), shown), CryoTheme.fade(0x50000000 | Theme.accent(), shown));
		Glyph.SEARCH.draw(c, x + 4, y + 3, CryoTheme.fade(CryoTheme.ICE, shown));
		Ui.text(c, client.font, text, x + 16, y + 4, CryoTheme.fade(0xFFE6F2FF, shown), true);
		if (aw > 0) Ui.text(c, client.font, away, x + 16 + tw + 8, y + 4, CryoTheme.fade(0xFF9FB8CC, shown), true);
		// how far the wheel has come
		float part = (float) (Math.log(factor() / LEAST) / Math.log(MOST / LEAST));
		int full = Math.round((w - 2) * Math.max(0f, Math.min(1f, part)));
		c.fill(x + 1, y + 14, x + 1 + full, y + 15, CryoTheme.fade(0xFF000000 | Theme.accent(), shown));
	}

	/** Blocks to what one looks at, -1 if there is only sky. */
	private static int measure(Minecraft client) {
		HitResult hit = client.getCameraEntity() == null ? null : client.getCameraEntity().pick(400, 1f, false);
		Vec3 eye = client.gameRenderer.mainCamera().position();
		if (hit != null && hit.getType() != HitResult.Type.MISS) return (int) Math.round(hit.getLocation().distanceTo(eye));
		return FarWorld.range(eye, client.getCameraEntity().getViewVector(1f));
	}
}
