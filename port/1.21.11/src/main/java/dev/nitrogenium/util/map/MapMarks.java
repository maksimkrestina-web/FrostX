package dev.nitrogenium.util.map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** The little pictures of the maps for the 3D one. */
public final class MapMarks {
	private MapMarks() {
	}

	/** Before the others. False if they could not be made. */
	public static boolean ready(Minecraft client) {
		return MapArt.sprites(client, MapArt.density(client, false));
	}

	public static void pin(GuiGraphics c, int x, int y, int color, int shadow) {
		MapArt.spriteCentered(c, MapArt.PIN_SHADOW, x, y, shadow);
		MapArt.spriteCentered(c, MapArt.PIN, x, y, color);
	}

	/** @param turn 0: up */
	public static void arrow(GuiGraphics c, float x, float y, float turn, int color) {
		var m = c.pose();
		m.pushMatrix();
		m.translate(x, y);
		m.scale(1.3f, 1.3f);
		m.rotate(turn);
		MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, dev.nitrogenium.egg.Eggs.arrow(color));
		m.popMatrix();
	}
}
