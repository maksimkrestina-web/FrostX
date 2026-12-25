package dev.nitrogenium.gui.hud;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;

/**
 * A panel on the screen: lines with a sign, a text, a value at the right and maybe a bar below. Its owner fills it when something
 * has changed; a frame only draws what has been laid out. Comes in from the nearest edge of the screen and leaves the same way, and
 * keeps its width while numbers change.
 */
public final class Card {
	public static final int LINE = 11, EDGE = 5;
	private static final int SIGN = 13, GAP = 10;

	private static final class Line {
		Glyph sign;
		ItemStack item = ItemStack.EMPTY;
		ResourceLocation picture;
		int signColor, leftW, rightW, height, barColor;
		FormattedCharSequence left, right;
		float bar, shown;
	}

	/** Something of the owner's above the lines. */
	public interface Top {
		void draw(GuiGraphics c, Font font, int w, float there);
	}

	private final HudLayout.Panel panel;
	private Top top;
	private int topW, topH;
	private final ArrayList<Line> lines = new ArrayList<>();
	private int count, high;
	private float wide;
	private int content;
	private long last, narrower;
	private float there;

	public Card(HudLayout.Panel panel) {
		this.panel = panel;
	}

	/** Begins anew. */
	public Card clear() {
		count = 0;
		top = null;
		return this;
	}

	public Card top(int w, int h, Top what) {
		top = what;
		topW = w;
		topH = h;
		return this;
	}

	/** Another line. The sign may be null. */
	public Card line(Glyph sign, int signColor, Component text) {
		if (count == lines.size()) lines.add(new Line());
		Line l = lines.get(count++);
		l.sign = sign;
		l.item = ItemStack.EMPTY;
		l.picture = null;
		l.signColor = signColor;
		l.left = text.getVisualOrderText();
		l.right = null;
		l.bar = -1f;
		return this;
	}

	/** An item instead of a sign, as high as it is. */
	public Card item(ItemStack stack) {
		lines.get(count - 1).item = stack;
		return this;
	}

	/** A picture of the interface atlas, 18 by 18, instead of a sign. */
	public Card picture(ResourceLocation id) {
		lines.get(count - 1).picture = id;
		return this;
	}

	/** At the right end of the last line. */
	public Card value(Component text) {
		lines.get(count - 1).right = text.getVisualOrderText();
		return this;
	}

	/** Below the last line, 0 to 1. */
	public Card bar(float part, int color) {
		Line l = lines.get(count - 1);
		l.bar = Math.max(0f, Math.min(1f, part));
		l.barColor = color;
		return this;
	}

	/** Everything is there. */
	public void done(Font font) {
		int w = top == null ? 0 : topW;
		high = EDGE * 2 - 2 + (top == null ? 0 : topH + (count > 0 ? 4 : 1));
		for (int i = 0; i < count; i++) {
			Line l = lines.get(i);
			l.leftW = font.width(l.left);
			l.rightW = l.right == null ? 0 : font.width(l.right);
			boolean item = !l.item.isEmpty() || l.picture != null;
			l.height = (item ? 17 : LINE) + (l.bar >= 0f ? 3 : 0);
			high += l.height;
			w = Math.max(w, (item ? 20 : l.sign != null ? SIGN : 0) + l.leftW + (l.right == null ? 0 : GAP + l.rightW));
		}
		for (int i = count; i < lines.size(); i++) {
			lines.get(i).item = ItemStack.EMPTY;
			lines.get(i).left = lines.get(i).right = null;
		}
		content = w + EDGE * 2;
	}

	public boolean isEmpty() {
		return count == 0 && top == null;
	}

	/** One step of its motion; false if there is nothing to draw. */
	public boolean step(boolean wanted) {
		long now = System.nanoTime();
		float dt = last == 0 ? 0f : Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		if (HudLayout.editing) wanted = !isEmpty();
		there = CryoTheme.approach(there, wanted ? 1f : 0f, wanted ? 14f : 20f, dt);
		if (there < 0.02f) {
			wide = 0f;
			return false;
		}
		// wider at once, narrower only if it stays so for a while
		if (content >= wide || wide == 0f) {
			wide = content;
			narrower = now;
		} else if (now - narrower > 1_500_000_000L) {
			wide = CryoTheme.approach(wide, content, 10f, dt);
			if (wide - content < 0.5f) wide = content;
		}
		for (int i = 0; i < count; i++) {
			Line l = lines.get(i);
			if (l.bar >= 0f) l.shown = Math.abs(l.shown - l.bar) > 0.5f ? l.bar : CryoTheme.approach(l.shown, l.bar, 9f, dt);
		}
		return !isEmpty();
	}

	public int width() {
		return Math.round(wide);
	}

	public int height() {
		return high;
	}

	public void draw(GuiGraphics c, Font font, int defX, int defY) {
		int w = width(), h = high;
		HudLayout.begin(c, panel, defX, defY, w, h);
		enter(c, panel, there);
		surface(c, w, h, there);
		int y = EDGE - 1;
		if (top != null) {
			Ui.push(c);
			Ui.move(c, EDGE, EDGE);
			top.draw(c, font, w - EDGE * 2, there);
			Ui.pop(c);
			y += topH + 4;
		}
		for (int i = 0; i < count; i++) {
			Line l = lines.get(i);
			int x = EDGE, ty = y + 1;
			if (l.picture != null) {
				Ui.sprite(c, l.picture, x - 3, y - 1, 18, 18, CryoTheme.fade(0xFFFFFFFF, there));
				x += 18;
				ty = y + 4;
			} else if (!l.item.isEmpty()) {
				if (there > 0.4f) Ui.item(c, l.item, x - 2, y);
				x += 18;
				ty = y + 5;
			} else if (l.sign != null) {
				l.sign.draw(c, x, y + 1, CryoTheme.fade(l.signColor, there));
				x += SIGN;
			}
			if (there > 0.06f) {
				Ui.text(c, font, l.left, x, ty + 1, CryoTheme.fade(0xFFE6F2FF, there), true);
				if (l.right != null) Ui.text(c, font, l.right, w - EDGE - l.rightW, ty + 1, CryoTheme.fade(0xFFE6F2FF, there), true);
			}
			if (l.bar >= 0f) bar(c, x, y + l.height - 2, w - EDGE - x, l.shown, CryoTheme.fade(l.barColor, there), there);
			y += l.height;
		}
		HudLayout.end(c);
	}

	/** A thin bar with its empty part. */
	public static void bar(GuiGraphics c, int x, int y, int w, float part, int color, float there) {
		if (w <= 0) return;
		c.fill(x, y, x + w, y + 1, CryoTheme.fade(0x50A5C4DD, there));
		int full = Math.round(w * Math.max(0f, Math.min(1f, part)));
		if (full > 0) c.fill(x, y, x + full, y + 1, color);
	}

	/** Moves what follows by what is left of the way from the nearest edge of the screen. */
	public static void enter(GuiGraphics c, HudLayout.Panel panel, float there) {
		if (there >= 1f) return;
		int[] r = HudLayout.rect(panel);
		if (r == null) return;
		float way = 14f * (1f - CryoTheme.easeOutCubic(there));
		int sw = c.guiWidth(), sh = c.guiHeight(), left = r[0], right = sw - r[0] - r[2], top = r[1], bottom = sh - r[1] - r[3], least = Math.min(Math.min(left, right), Math.min(top, bottom));
		if (least == left) Ui.move(c, -way, 0f);
		else if (least == right) Ui.move(c, way, 0f);
		else if (least == top) Ui.move(c, 0f, -way);
		else Ui.move(c, 0f, way);
	}

	/** The pane of a panel: dark glass with a line of light at its left. */
	public static void surface(GuiGraphics c, int w, int h, float there) {
		CryoTheme.glass(c, 0, 0, w, h, CryoTheme.fade(HudLayout.bg(0x9C000000 | Theme.base()), there), CryoTheme.fade(HudLayout.border(0x3C000000 | Theme.accent()), there));
		c.fill(0, 2, 1, h - 2, CryoTheme.fade(HudLayout.border(0xE0000000 | Theme.accent()), there));
	}

	/** Leaving the world. */
	public void forget() {
		count = 0;
		top = null;
		there = wide = 0f;
		for (Line l : lines) {
			l.item = ItemStack.EMPTY;
			l.left = l.right = null;
		}
	}
}
