package dev.nitrogenium.gui.cryo;

import dev.nitrogenium.util.Ui;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Button in the Nitrogenium menu style (frosted glass, ice border that lights up on hover, cyan
 * primary variant), usable on any screen: container screens, chat, pause menu, our own screens.
 */
public final class CryoButton extends AbstractWidget {
	private final Consumer<CryoButton> action;
	private boolean primary;
	private boolean danger;
	private dev.nitrogenium.gui.hud.Glyph sign;
	private boolean lit;
	private float hover;
	private long lastFrame;

	public CryoButton(int x, int y, int w, int h, Component label, Consumer<CryoButton> action) {
		super(x, y, w, h, label);
		this.action = action;
	}

	public CryoButton primary() {
		primary = true;
		return this;
	}

	public CryoButton danger() {
		danger = true;
		return this;
	}

	/** A sign instead of words. */
	public CryoButton sign(dev.nitrogenium.gui.hud.Glyph sign) {
		this.sign = sign;
		return this;
	}

	/** Shows that what it stands for is on. */
	public CryoButton lit(boolean on) {
		lit = on;
		return this;
	}

	public CryoButton tooltip(Component text) {
		setTooltip(Tooltip.create(text));
		return this;
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor c) {
		int mouseX = c.mouseX();
		int mouseY = c.mouseY();
		float delta = c.partialTicks();
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		hover = CryoTheme.approach(hover, active && isHovered() ? 1f : 0f, 14f, dt);
		int x = getX(), y = getY(), w = getWidth(), h = getHeight();
		int accent = danger ? CryoTheme.ROSE : CryoTheme.CYAN;
		if (!active) {
			CryoTheme.glass(c, x, y, w, h, CryoTheme.alpha(CryoTheme.SLATE_DARK, 0xC0), CryoTheme.alpha(CryoTheme.BORDER, 0x40));
		} else if (primary || lit) {
			CryoTheme.rounded(c, x, y, w, h, CryoTheme.lerpColor(CryoTheme.CYAN_DEEP, accent, hover));
			CryoTheme.outline(c, x, y, w, h, CryoTheme.BORDER_HI);
		} else {
			CryoTheme.glass(c, x, y, w, h, CryoTheme.PANEL_RAISED, CryoTheme.lerpColor(CryoTheme.BORDER, danger ? CryoTheme.ROSE : CryoTheme.BORDER_HI, hover));
			if (hover > 0.01f) CryoTheme.rounded(c, x + 1, y + 1, w - 2, h - 2, CryoTheme.alpha(accent, (int) (0x22 * hover)));
		}
		if (sign != null) {
			sign.draw(c, x + (w - 9 + 1) / 2, y + (h - 9 + 1) / 2, !active ? CryoTheme.TEXT_DISABLED : primary || lit ? 0xFFFFFFFF : CryoTheme.lerpColor(CryoTheme.TEXT_DIM, danger ? CryoTheme.ROSE : CryoTheme.BORDER_HI, hover));
			return;
		}
		var tr = Minecraft.getInstance().font;
		int color = !active ? CryoTheme.TEXT_MUTED : primary ? 0xFFFFFFFF
				: CryoTheme.lerpColor(CryoTheme.TEXT_DIM, danger ? CryoTheme.ROSE : CryoTheme.TEXT, hover);
		String s = tr.plainSubstrByWidth(getMessage().getString(), Math.max(0, w - 6));
		Ui.text(c, tr, s, x + (w - tr.width(s)) / 2, y + (h - 8) / 2, color, false);
	}

	@Override
	public void onClick(MouseButtonEvent click, boolean doubled) {
		action.accept(this);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput builder) {
		defaultButtonNarrationText(builder);
	}
}
