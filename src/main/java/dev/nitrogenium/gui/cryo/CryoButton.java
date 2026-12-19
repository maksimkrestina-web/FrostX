package dev.nitrogenium.gui.cryo;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;

/**
 * Button in the Nitrogenium menu style (frosted glass, ice border that lights up on hover, cyan
 * primary variant), usable on any screen: container screens, chat, pause menu, our own screens.
 */
public final class CryoButton extends ClickableWidget {
	private final Consumer<CryoButton> action;
	private boolean primary;
	private boolean danger;
	private float hover;
	private long lastFrame;

	public CryoButton(int x, int y, int w, int h, Text label, Consumer<CryoButton> action) {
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

	public CryoButton tooltip(Text text) {
		setTooltip(Tooltip.of(text));
		return this;
	}

	@Override
	protected void renderWidget(DrawContext c, int mouseX, int mouseY, float delta) {
		long now = System.nanoTime();
		float dt = lastFrame == 0 ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
		lastFrame = now;
		hover = CryoTheme.approach(hover, active && isHovered() ? 1f : 0f, 14f, dt);
		int x = getX(), y = getY(), w = getWidth(), h = getHeight();
		int accent = danger ? CryoTheme.ROSE : CryoTheme.CYAN;
		if (!active) {
			CryoTheme.glass(c, x, y, w, h, CryoTheme.alpha(CryoTheme.SLATE_DARK, 0xC0), CryoTheme.alpha(CryoTheme.BORDER, 0x40));
		} else if (primary) {
			CryoTheme.rounded(c, x, y, w, h, CryoTheme.lerpColor(0xFF0369A1, accent, hover));
			CryoTheme.outline(c, x, y, w, h, CryoTheme.BORDER_HI);
		} else {
			CryoTheme.glass(c, x, y, w, h, CryoTheme.PANEL_RAISED, CryoTheme.lerpColor(CryoTheme.BORDER, danger ? CryoTheme.ROSE : CryoTheme.BORDER_HI, hover));
			if (hover > 0.01f) CryoTheme.rounded(c, x + 1, y + 1, w - 2, h - 2, CryoTheme.alpha(accent, (int) (0x22 * hover)));
		}
		var tr = MinecraftClient.getInstance().textRenderer;
		int color = !active ? CryoTheme.TEXT_MUTED : primary ? 0xFFFFFFFF
				: CryoTheme.lerpColor(CryoTheme.TEXT_DIM, danger ? CryoTheme.ROSE : CryoTheme.TEXT, hover);
		String s = tr.trimToWidth(getMessage().getString(), Math.max(0, w - 6));
		c.drawText(tr, s, x + (w - tr.getWidth(s)) / 2, y + (h - 8) / 2, color, false);
	}

	@Override
	public void onClick(Click click, boolean doubled) {
		action.accept(this);
	}

	@Override
	protected void appendClickableNarrations(NarrationMessageBuilder builder) {
		appendDefaultNarrations(builder);
	}
}
