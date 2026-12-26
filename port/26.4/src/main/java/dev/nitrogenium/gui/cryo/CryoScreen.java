package dev.nitrogenium.gui.cryo;

import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Base for Nitrogenium's small screens (chat history, waypoints...): the options screen's obsidian
 * backdrop, header band with the ice edge and snowflake title, and helpers for glass panels and
 * text fields, so every screen of the mod looks like one family.
 */
public abstract class CryoScreen extends Screen {
	protected static final int HEADER = 22;
	protected final Screen parent;

	protected CryoScreen(Component title, Screen parent) {
		super(title);
		this.parent = parent;
	}

	@Override
	public void onClose() {
		if (minecraft != null) minecraft.gui.setScreen(parent);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor c) {
		int mouseX = c.mouseX();
		int mouseY = c.mouseY();
		float delta = c.partialTicks();
		super.extractBackground(c);
		c.fill(0, 0, width, height, CryoTheme.OBSIDIAN);
		drawHeader(c);
		drawContent(c, mouseX, mouseY, delta);
	}

	/** The screen's own drawing, under its widgets (buttons and fields are drawn on top). */
	protected abstract void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta);

	private void drawHeader(GuiGraphicsExtractor c) {
		c.fill(0, 0, width, HEADER, CryoTheme.PANEL);
		c.fill(0, HEADER - 1, width, HEADER, CryoTheme.BORDER);
		c.fill(0, 0, width, 1, CryoTheme.alpha(CryoTheme.ICE, 0x99));
		Icons.SNOWFLAKE.draw(c, 8, 7, CryoTheme.ICE);
		Ui.text(c, font, CryoTheme.fit(font, title.getString(), width - 29), 21, 8, CryoTheme.TEXT, true);
	}

	/** Glass panel in the menu style. */
	protected void panel(GuiGraphicsExtractor c, int x, int y, int w, int h) {
		CryoTheme.glass(c, x, y, w, h, CryoTheme.PANEL, CryoTheme.BORDER);
	}

	/** Text field without vanilla's frame; {@link #fieldFrame} draws the themed one behind it. */
	protected EditBox field(int x, int y, int w, int h, Component label) {
		EditBox f = new EditBox(font, x + 4, y + (h - 8) / 2, w - 8, 10, label);
		f.setBordered(false);
		return f;
	}

	protected void fieldFrame(GuiGraphicsExtractor c, EditBox f) {
		int x = f.getX() - 4, y = f.getY() - 6, w = f.getWidth() + 8, h = 20;
		CryoTheme.glass(c, x, y, w, h, CryoTheme.SLATE_DARK, f.isFocused() ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
	}
}
