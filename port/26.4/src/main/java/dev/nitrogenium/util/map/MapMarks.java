package dev.nitrogenium.util.map;

import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The little pictures of the maps for the 3D one. */
public final class MapMarks {
	private MapMarks() {
	}

	/** Before the others. False if they could not be made. */
	public static boolean ready(Minecraft client) {
		return MapArt.sprites(client, MapArt.density(client, false));
	}

	public static void pin(GuiGraphicsExtractor c, int x, int y, int color, int shadow) {
		MapArt.spriteCentered(c, MapArt.PIN_SHADOW, x, y, shadow);
		MapArt.spriteCentered(c, MapArt.PIN, x, y, color);
	}

	/** @param turn 0: up */
	public static void arrow(GuiGraphicsExtractor c, float x, float y, float turn, int color) {
		Ui.push(c);
		Ui.move(c, x, y);
		Ui.grow(c, 1.3f, 1.3f);
		Ui.turn(c, turn);
		MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, dev.nitrogenium.egg.Eggs.arrow(color));
		Ui.pop(c);
	}
}
