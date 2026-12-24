package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.FreeLook;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.map.Waypoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Mth;

/**
 * Compass strip at the top of the screen: the sides of the world slide past as the player turns,
 * waypoints show as coloured diamonds in their direction (also those behind other terrain or off
 * screen), and the number in the middle is the exact heading, 0 being north.
 */
public final class CompassBar {
	private static final int W = 190, H = 19;
	/** Degrees shown across the whole strip. */
	private static final float SPAN = 150f;
	private static final String[] KEYS = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
	private static final String[] NAMES = new String[8];
	private static final int[] WIDTHS = new int[8];
	private static String language;
	private static int shownHeading = -1, headingW;
	private static String headingText = "";
	private static final double[] TARGET = new double[3];

	private CompassBar() {
	}

	/** Heading in degrees, 0 = north, 90 = east, from the game's yaw (0 = south). */
	static float heading(float yaw) {
		return Mth.positiveModulo(yaw + 180f, 360f);
	}

	/** Heading from one point to another. */
	static float headingTo(double dx, double dz) {
		return Mth.positiveModulo((float) Math.toDegrees(Math.atan2(dx, -dz)), 360f);
	}

	/** Name of a side of the world in the game's language: 0 = north, clockwise in steps of 45 degrees. */
	public static String side(Minecraft client, int i) {
		String lang = client.getLanguageManager().getSelected();
		if (!lang.equals(language)) {
			language = lang;
			for (int k = 0; k < 8; k++) {
				NAMES[k] = I18n.get("nitrogenium.compass." + KEYS[k]);
				WIDTHS[k] = client.font.width(NAMES[k]);
			}
		}
		return NAMES[i];
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		Font font = client.font;
		float yaw = FreeLook.overridesCamera() ? FreeLook.yaw() : client.player.getYRot();
		float head = heading(yaw);
		side(client, 0);
		int defX = (c.guiWidth() - HudLayout.scaled(W)) / 2;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + HudLayout.scaled(W));
		HudLayout.begin(c, HudLayout.Panel.COMPASS, defX, below > 0 ? below + 3 : 3, W, H);
		CryoTheme.glass(c, 0, 0, W, H, HudLayout.bg(0x8C0B1017), HudLayout.border(CryoTheme.BORDER));
		float perDegree = W / SPAN;
		for (int deg = 0; deg < 360; deg += 15) {
			float d = Mth.wrapDegrees(deg - head);
			int x = Math.round(W / 2f + d * perDegree);
			if (x < 4 || x > W - 5) continue;
			float a = fade(x);
			if (deg % 45 == 0) {
				int i = deg / 45, tx = x - WIDTHS[i] / 2;
				if (tx < 2 || tx + WIDTHS[i] > W - 2) continue;
				int col = i == 0 ? 0xFFFF6B7E : i % 2 == 0 ? 0xFFFFFFFF : 0xFF94A3B8;
				Ui.text(c, font, NAMES[i], tx, 2, CryoTheme.withAlpha(col, Math.max(0.1f, a)), false);
			} else {
				c.fill(x, 4, x + 1, 8, CryoTheme.withAlpha(0xFF94A3B8, a * 0.7f));
			}
		}
		if (NitrogeniumConfig.get().waypoints) {
			String dim = Waypoints.dimension(client);
			for (Waypoints.Waypoint w : Waypoints.all()) {
				if (!w.visible || !Waypoints.place(w, dim, TARGET)) continue;
				double dx = TARGET[0] + 0.5 - client.player.getX(), dz = TARGET[2] + 0.5 - client.player.getZ();
				if (dx * dx + dz * dz < 4) continue;
				float d = Mth.wrapDegrees(headingTo(dx, dz) - head);
				// out of the strip: a mark at the edge on the side to turn to
				int x = Math.round(Math.max(5f, Math.min(W - 6f, W / 2f + d * perDegree)));
				int col = w.color | 0xFF000000;
				for (int i = 0; i <= 2; i++) {
					c.fill(x - i, 11 + i, x + i + 1, 12 + i, col);
					c.fill(x - i, 16 - i, x + i + 1, 17 - i, col);
				}
			}
		}
		int h = Math.round(head) % 360;
		if (h != shownHeading) {
			shownHeading = h;
			headingText = h + "\u00b0";
			headingW = font.width(headingText);
		}
		c.fill(W / 2, 0, W / 2 + 1, 2, CryoTheme.ICE);
		CryoTheme.tag(c, W / 2 - headingW / 2 - 3, H - 3, headingW + 6, 11, HudLayout.bg(0xD80B1017));
		Ui.text(c, font, headingText, W / 2 - headingW / 2, H - 1, CryoTheme.ICE, false);
		HudLayout.end(c);
	}

	/** Letters fade out towards the ends of the strip. */
	private static float fade(int x) {
		float edge = Math.min(x, W - x) / (W * 0.25f);
		return Math.min(1f, Math.max(0f, edge));
	}
}
