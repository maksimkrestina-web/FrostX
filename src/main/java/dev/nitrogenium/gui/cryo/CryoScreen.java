package dev.nitrogenium.gui.cryo;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/**
 * Base for Nitrogenium's small screens (chat history, waypoints...): the options screen's obsidian
 * backdrop, header band with the aurora edge and snowflake title, and helpers for glass panels and
 * text fields, so every screen of the mod looks like one family.
 */
public abstract class CryoScreen extends Screen {
	protected static final int HEADER = 22;
	protected final Screen parent;
	private long start = System.nanoTime();

	protected CryoScreen(Text title, Screen parent) {
		super(title);
		this.parent = parent;
	}

	@Override
	public void close() {
		if (client != null) client.setScreen(parent);
	}

	@Override
	public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) {
		super.renderBackground(c, mouseX, mouseY, delta);
		c.fill(0, 0, width, height, CryoTheme.OBSIDIAN);
		drawHeader(c);
		drawContent(c, mouseX, mouseY, delta);
	}

	/** The screen's own drawing, under its widgets (buttons and fields are drawn on top). */
	protected abstract void drawContent(DrawContext c, int mouseX, int mouseY, float delta);

	private void drawHeader(DrawContext c) {
		float time = (System.nanoTime() - start) / 1e9f;
		c.fill(0, 0, width, HEADER, CryoTheme.PANEL);
		c.fill(0, HEADER - 1, width, HEADER, CryoTheme.BORDER);
		for (int x = 0; x < width; x += 4) {
			float k = 0.5f + 0.5f * (float) Math.sin(time * 0.9f + x * 0.018f);
			float k2 = 0.5f + 0.5f * (float) Math.sin(time * 0.6f - x * 0.011f + 1.7f);
			int col = CryoTheme.lerpColor(CryoTheme.CYAN, CryoTheme.lerpColor(CryoTheme.ICE, CryoTheme.VIOLET, k2), k);
			c.fill(x, 0, Math.min(width, x + 4), 2, CryoTheme.withAlpha(col, 0.95f));
		}
		Icons.SNOWFLAKE.draw(c, 8, 7, CryoTheme.ICE);
		c.drawText(textRenderer, title, 21, 8, CryoTheme.TEXT, true);
	}

	/** Glass panel in the menu style. */
	protected void panel(DrawContext c, int x, int y, int w, int h) {
		CryoTheme.glass(c, x, y, w, h, CryoTheme.PANEL, CryoTheme.BORDER);
	}

	/** Text field without vanilla's frame; {@link #fieldFrame} draws the themed one behind it. */
	protected TextFieldWidget field(int x, int y, int w, int h, Text label) {
		TextFieldWidget f = new TextFieldWidget(textRenderer, x + 4, y + (h - 8) / 2, w - 8, 10, label);
		f.setDrawsBackground(false);
		return f;
	}

	protected void fieldFrame(DrawContext c, TextFieldWidget f) {
		int x = f.getX() - 4, y = f.getY() - 6, w = f.getWidth() + 8, h = 20;
		CryoTheme.glass(c, x, y, w, h, CryoTheme.SLATE_DARK, f.isFocused() ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
	}
}
