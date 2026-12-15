package dev.frostx.gui.option;

import net.minecraft.client.gui.widget.ClickableWidget;

/** One row cell in the FrostX options screen. */
public interface OptionEntry {
	ClickableWidget createWidget(int x, int y, int width);
}
