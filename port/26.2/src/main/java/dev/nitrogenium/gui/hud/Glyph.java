package dev.nitrogenium.gui.hud;

import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/** The small signs of the panels, 9 by 9. Drawn by {@code tools/glyphs.py}; white, so they take any colour. */
public enum Glyph {
	PIN, PORTAL, SPEED, COMPASS, LEAF, BULB, CHART, SIGNAL, SKULL, THERMO, CLOCK, BATTERY, SUN, MOON, BED, HEART, SHIELD, PICK, CHECK, CROSS, FOOD, STAR, UP, DOWN, WINGS, ROCKET, LOCK, COPY, SEARCH, PERSON, EYE, CAMERA, WARN, AIR, PLUS, BAG, MAP, FLAG, TRASH, SHARE, SORT, PUT, TAKE, BOLT, MOUSE, CHAT, GEM, GRID, MINUS, MARK, PEN;

	public static final int SIZE = 9;
	private final Identifier id = Ui.id("glyph/" + name().toLowerCase(Locale.ROOT));

	public void draw(GuiGraphicsExtractor c, int x, int y, int color) {
		if (color >>> 24 > 3) Ui.sprite(c, id, x, y, SIZE, SIZE, color);
	}
}
