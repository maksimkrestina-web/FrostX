package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.map.Waypoints;
import dev.nitrogenium.util.view.FreeLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;

/**
 * A strip at the top of the screen that slides as one turns: the sides of the world, the marks of the map in their direction, and the
 * place of the last death. The mark one looks at says its name and how far it is.
 */
public final class CompassBar {
	private static final int W = 200, H = 20;
	/** Degrees across the whole strip. */
	private static final float SPAN = 150f, STEP = W / SPAN;
	private static final String[] KEYS = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
	private static final String[] NAMES = new String[8];
	private static final int[] WIDTHS = new int[8];
	private static String language;
	private static final double[] AT = new double[3];
	private static String under = "";
	private static int underW, underFar = -1;
	private static Object underOf;
	private static float named;
	private static long last;

	private CompassBar() {
	}

	/** 0 is north and 90 east; the game counts from the south. */
	static float heading(float yaw) {
		return Mth.positiveModulo(yaw + 180f, 360f);
	}

	static float headingTo(double dx, double dz) {
		return Mth.positiveModulo((float) Math.toDegrees(Math.atan2(dx, -dz)), 360f);
	}

	/** Name of a side of the world, clockwise from the north in steps of 45 degrees. */
	public static String side(Minecraft client, int i) {
		String now = client.getLanguageManager().getSelected();
		if (!now.equals(language)) {
			language = now;
			for (int k = 0; k < 8; k++) {
				NAMES[k] = I18n.get("nitrogenium.compass." + KEYS[k]);
				WIDTHS[k] = client.font.width(NAMES[k]);
			}
		}
		return NAMES[i];
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.compassBar) return;
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		Font font = client.font;
		float head = heading(FreeLook.overridesCamera() ? FreeLook.yaw() : client.player.getYRot());
		side(client, 0);
		int w = HudLayout.scaled(W), x0 = (c.guiWidth() - w) / 2, below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, x0, x0 + w);
		HudLayout.begin(c, HudLayout.Panel.COMPASS, x0, below > 0 ? below + 3 : 3, W, H);
		CryoTheme.glass(c, 0, 0, W, H, HudLayout.bg(0x8C000000 | Theme.base()), HudLayout.border(0x3C000000 | Theme.accent()));
		c.fill(W / 2 - 22, 0, W / 2 + 23, 1, HudLayout.border(0xE0000000 | Theme.accent()));
		for (int deg = 0; deg < 360; deg += 15) {
			float x = W / 2f + Mth.wrapDegrees(deg - head) * STEP;
			if (x < 3 || x > W - 4) continue;
			float a = Math.min(1f, Math.min(x, W - x) / (W * 0.22f));
			Ui.push(c);
			Ui.move(c, x, 0f);
			if (deg % 45 != 0) c.fill(0, 5, 1, 9, CryoTheme.withAlpha(0xFF94A3B8, a * 0.75f));
			else {
				int i = deg / 45;
				if (a > 0.08f) Ui.text(c, font, NAMES[i], -WIDTHS[i] / 2, 3, CryoTheme.withAlpha(i == 0 ? 0xFFFF6B7E : i % 2 == 0 ? 0xFFFFFFFF : 0xFF94A3B8, a), i % 2 == 0);
			}
			Ui.pop(c);
		}
		Object nearest = null;
		String name = "";
		float best = 7f;
		double far = 0;
		if (cfg.waypoints) {
			String here = Waypoints.dimension(client);
			for (Waypoints.Waypoint p : Waypoints.all()) {
				if (!p.visible || !Waypoints.place(p, here, AT)) continue;
				double dx = AT[0] + 0.5 - client.player.getX(), dz = AT[2] + 0.5 - client.player.getZ();
				if (dx * dx + dz * dz < 4) continue;
				float d = Mth.wrapDegrees(headingTo(dx, dz) - head);
				mark(c, d, null, p.color | 0xFF000000);
				if (Math.abs(d) < best) {
					best = Math.abs(d);
					nearest = p;
					name = p.name;
					far = Math.hypot(dx, dz);
				}
			}
		}
		if (cfg.deathCoordinates && cfg.lastDeathDimension != null && cfg.lastDeathDimension.equals(Ui.dimension(client.level))) {
			double dx = cfg.lastDeathX + 0.5 - client.player.getX(), dz = cfg.lastDeathZ + 0.5 - client.player.getZ();
			float d = Mth.wrapDegrees(headingTo(dx, dz) - head);
			mark(c, d, Glyph.SKULL, 0xFFFF8792);
			if (Math.abs(d) < best) {
				nearest = Glyph.SKULL;
				name = I18n.get("nitrogenium.map.death");
				far = Math.hypot(dx, dz);
			}
		}
		if (nearest != null && (nearest != underOf || (int) far != underFar)) {
			underOf = nearest;
			underFar = (int) far;
			under = name + "  " + I18n.get("nitrogenium.info.blocks", underFar);
			underW = font.width(under);
		}
		named = CryoTheme.approach(named, nearest != null ? 1f : 0f, 14f, dt);
		if (named > 0.05f) {
			int x = (W - underW) / 2;
			CryoTheme.tag(c, x - 5, H + 2, underW + 10, 12, CryoTheme.fade(HudLayout.bg(0xA8000000 | Theme.base()), named));
			Ui.text(c, font, under, x, H + 4, CryoTheme.fade(0xFFE6F2FF, named), true);
		} else if (nearest == null) underOf = null;
		HudLayout.end(c);
	}

	/** A mark in its direction; out of the strip it waits at the edge one has to turn to. */
	private static void mark(GuiGraphicsExtractor c, float d, Glyph sign, int color) {
		float x = Math.max(6f, Math.min(W - 6f, W / 2f + d * STEP));
		Ui.push(c);
		Ui.move(c, x, 0f);
		if (sign != null) sign.draw(c, -4, 10, color);
		else for (int i = 0; i <= 2; i++) {
			c.fill(-i, 11 + i, i + 1, 12 + i, color);
			c.fill(-i, 16 - i, i + 1, 17 - i, color);
		}
		Ui.pop(c);
	}
}
