package dev.nitrogenium.gui.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * Panel editor: the game keeps running behind it with the real HUD, and every Nitrogenium panel
 * can be dragged with a finger or the mouse. Panels snap to the screen edges; a double tap puts a
 * panel back in its automatic place.
 */
public final class HudEditorScreen extends Screen {
	private static final int SNAP = 6;
	private final Screen parent;
	private HudLayout.Panel dragging;
	private double grabX, grabY;
	private long lastTap;
	private HudLayout.Panel lastTapPanel;

	public HudEditorScreen(Screen parent) {
		super(Text.translatable("nitrogenium.editor.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		HudLayout.editing = true;
		Text resetLabel = Text.translatable("nitrogenium.editor.reset");
		int bw = Math.max(90, textRenderer.getWidth(resetLabel) + 16);
		int y = height - 26;
		addDrawableChild(ButtonWidget.builder(resetLabel, b -> {
			double[][] p = NitrogeniumConfig.get().hudPositions;
			for (double[] pos : p) {
				pos[0] = -1;
				pos[1] = -1;
			}
		}).dimensions(width / 2 - bw - 4, y, bw, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(width / 2 + 4, y, bw, 20).build());
	}

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		// no blur or darkening: the real HUD and world stay visible while arranging
	}

	@Override
	public void render(DrawContext c, int mouseX, int mouseY, float delta) {
		super.render(c, mouseX, mouseY, delta);
		boolean any = false;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (r == null) continue;
			any = true;
			boolean active = p == dragging;
			boolean over = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3];
			int col = active ? CryoTheme.CYAN : over ? 0xFFE0F2FE : 0x99E0F2FE;
			CryoTheme.outline(c, r[0] - 1, r[1] - 1, r[2] + 2, r[3] + 2, col);
			if (over || active) {
				Text name = Text.translatable("nitrogenium.editor.panel." + p.name().toLowerCase(java.util.Locale.ROOT));
				int ty = r[1] + r[3] + 2 + 9 < height - 30 ? r[1] + r[3] + 2 : r[1] - 11;
				c.drawText(textRenderer, name, r[0], ty, col, true);
			}
		}
		Text hint = Text.translatable(any ? "nitrogenium.editor.hint" : "nitrogenium.editor.none");
		int hw = textRenderer.getWidth(hint);
		c.fill(width / 2 - hw / 2 - 4, height - 44, width / 2 + hw / 2 + 4, height - 31, 0xA0000000);
		c.drawText(textRenderer, hint, width / 2 - hw / 2, height - 41, 0xFFFFFFFF, false);
	}

	private HudLayout.Panel panelAt(double x, double y) {
		HudLayout.Panel found = null;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (r != null && x >= r[0] - 2 && x < r[0] + r[2] + 2 && y >= r[1] - 2 && y < r[1] + r[3] + 2) found = p;
		}
		return found;
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		HudLayout.Panel p = panelAt(click.x(), click.y());
		if (p == null) return false;
		long now = System.currentTimeMillis();
		if (p == lastTapPanel && now - lastTap < 350) {
			double[] pos = NitrogeniumConfig.get().hudPositions[p.ordinal()];
			pos[0] = -1;
			pos[1] = -1;
			lastTapPanel = null;
			return true;
		}
		lastTap = now;
		lastTapPanel = p;
		int[] r = HudLayout.rect(p);
		dragging = p;
		grabX = click.x() - r[0];
		grabY = click.y() - r[1];
		return true;
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (dragging == null) return super.mouseDragged(click, offsetX, offsetY);
		int[] r = HudLayout.rect(dragging);
		if (r == null) return true;
		double x = click.x() - grabX;
		double y = click.y() - grabY;
		double freeW = Math.max(1, width - r[2]);
		double freeH = Math.max(1, height - r[3]);
		if (x < SNAP) x = 0;
		if (freeW - x < SNAP) x = freeW;
		if (y < SNAP) y = 0;
		if (freeH - y < SNAP) y = freeH;
		double[] pos = NitrogeniumConfig.get().hudPositions[dragging.ordinal()];
		pos[0] = Math.max(0, Math.min(1, x / freeW));
		pos[1] = Math.max(0, Math.min(1, y / freeH));
		return true;
	}

	@Override
	public boolean mouseReleased(Click click) {
		dragging = null;
		return super.mouseReleased(click);
	}

	@Override
	public void close() {
		HudLayout.editing = false;
		NitrogeniumConfig.save();
		if (client != null) client.setScreen(parent);
	}

	@Override
	public void removed() {
		HudLayout.editing = false;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
