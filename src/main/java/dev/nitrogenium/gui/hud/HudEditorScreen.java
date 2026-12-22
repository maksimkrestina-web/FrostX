package dev.nitrogenium.gui.hud;

import dev.nitrogenium.compat.Gfx;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoTheme;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import dev.nitrogenium.compat.input.KeyEvent;
import dev.nitrogenium.compat.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import static dev.nitrogenium.gui.cryo.CryoTheme.*;

/**
 * Panel editor: the game keeps running behind it with the real HUD, and every Nitrogenium panel
 * can be dragged with a finger or the mouse.
 * <ul>
 *   <li>Panels snap to the screen edges and centre and to the other panels' edges and centres;
 *       dashed guide lines show what a panel snapped to. With the grid on, free positions move in
 *       8-pixel steps. Holding Alt places freely.</li>
 *   <li>A panel can never leave the window: positions are stored as a fraction of the free space,
 *       so they also stay inside after a resize or a GUI scale change.</li>
 *   <li>The dragged panel glides to the pointer with a time-based approach (same feel at any FPS).</li>
 *   <li>Keyboard: Tab picks a panel, arrows move it by 1 pixel (Shift: one grid step), Delete puts
 *       it back in its automatic place, G toggles the grid, Esc closes.</li>
 *   <li>A strip at the bottom shows live graphs of frame time, temperature and GC pauses, so the
 *       cost of the chosen layout can be watched while arranging.</li>
 * </ul>
 * A double tap puts a panel back in its automatic place.
 */
public final class HudEditorScreen extends Screen {
	private static boolean grid;

	private final Screen parent;
	private HudLayout.Panel dragging;
	private HudLayout.Panel selected;
	private double grabX, grabY;
	private long lastTap;
	private HudLayout.Panel lastTapPanel;
	private final long[] lastNanos = new long[1];
	private float dt;
	/** Where the dragged panel should go (GUI pixels) and where it is drawn now. */
	private float targetX, targetY, shownX, shownY;
	private boolean glide;
	private int guideX = -1, guideY = -1;
	private float guideAlpha;
	private final HudSnap.Axis axis = new HudSnap.Axis();
	private final int[] others = new int[HudLayout.Panel.values().length * 2];
	private CryoButton gridButton;
	private int stripY;
	/** Alt held: place freely without snapping (tracked from key events, no window polling). */
	private boolean altDown;

	public HudEditorScreen(Screen parent) {
		super(Component.translatable("nitrogenium.editor.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		HudLayout.editing = true;
		int bh = 18;
		stripY = height - bh - 8 - 30;
		int y = height - bh - 4;
		int bw = Math.max(60, Math.min(110, (width - 24) / 3));
		int x = width / 2 - (bw * 3 + 8) / 2;
		addRenderableWidget(new CryoButton(x, y, bw, bh, Component.translatable("nitrogenium.editor.reset"), b -> resetAll()).danger());
		gridButton = addRenderableWidget(new CryoButton(x + bw + 4, y, bw, bh, gridLabel(), b -> {
			grid = !grid;
			b.setMessage(gridLabel());
		}));
		addRenderableWidget(new CryoButton(x + 2 * (bw + 4), y, bw, bh, Component.translatable("gui.done"), b -> onClose()).primary());
	}

	private static Component gridLabel() {
		return Component.translatable(grid ? "nitrogenium.editor.grid_on" : "nitrogenium.editor.grid_off");
	}

	private static void resetAll() {
		for (double[] pos : NitrogeniumConfig.get().hudPositions) {
			pos[0] = -1;
			pos[1] = -1;
		}
	}

	private static void resetPanel(HudLayout.Panel p) {
		double[] pos = NitrogeniumConfig.get().hudPositions[p.ordinal()];
		pos[0] = -1;
		pos[1] = -1;
	}

	@Override
	public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {
		// no blur or darkening: the real HUD and world stay visible while arranging
	}

	@Override
	public void render(GuiGraphics c, int mouseX, int mouseY, float delta) {
		dt = frameDelta(lastNanos);
		if (dragging != null && glide) {
			shownX = approach(shownX, targetX, 28f, dt);
			shownY = approach(shownY, targetY, 28f, dt);
			store(dragging, Math.round(shownX), Math.round(shownY));
		}
		guideAlpha = approach(guideAlpha, dragging != null && (guideX >= 0 || guideY >= 0) ? 1f : 0f, FAST, dt);
		if (guideAlpha > 0.02f) {
			int col = withAlpha(ICE, 0.75f * guideAlpha);
			if (guideX >= 0) dashedV(c, Math.min(width - 1, guideX), 0, height, col);
			if (guideY >= 0) dashedH(c, 0, width, Math.min(height - 1, guideY), col);
		}
		if (grid) {
			for (int gx = HudSnap.GRID; gx < width; gx += HudSnap.GRID) {
				for (int gy = HudSnap.GRID; gy < stripY - 4; gy += HudSnap.GRID) c.fill(gx, gy, gx + 1, gy + 1, 0x40E0F2FE);
			}
		}

		boolean any = false;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (r == null) continue;
			any = true;
			boolean active = p == dragging || p == selected;
			boolean over = mouseX >= r[0] && mouseX < r[0] + r[2] && mouseY >= r[1] && mouseY < r[1] + r[3];
			int col = active ? ICE : over ? 0xFFE0F2FE : 0x99E0F2FE;
			outline(c, r[0] - 1, r[1] - 1, r[2] + 2, r[3] + 2, col);
			if (over || active) {
				String name = I18n.get("nitrogenium.editor.panel." + p.name().toLowerCase(Locale.ROOT));
				if (HudLayout.isCustom(p)) name += "  " + r[0] + ", " + r[1];
				int tw = font.width(name) + 6;
				int ty = r[1] + r[3] + 3 + 11 < stripY ? r[1] + r[3] + 3 : r[1] - 13;
				int tx = Math.max(1, Math.min(width - tw - 1, r[0]));
				tag(c, tx, ty, tw, 11, 0xD80B1017, alpha(col, 0x99));
				Gfx.text(c, font, name, tx + 3, ty + 2, col, false);
			}
		}

		drawStrip(c, any);
		super.render(c, mouseX, mouseY, delta);
	}

	/** Hint and the three live graphs above the buttons. */
	private void drawStrip(GuiGraphics c, boolean any) {
		int x0 = 6, w = width - 12, h = 28;
		glass(c, x0, stripY, w, h, 0xC80B1017, BORDER_SOFT);
		Component hint = Component.translatable(any ? "nitrogenium.editor.hint" : "nitrogenium.editor.none");
		Gfx.text(c, font, fit(font, hint.getString(), w - 8), x0 + 4, stripY + 3, TEXT_DIM, false);
		int gy = stripY + 14;
		int gh = 11;
		int gw = (w - 8 - 2 * 6) / 3;
		int gx = x0 + 4;
		float frame = HudHistory.latest(HudHistory.FRAME_MS);
		float temp = HudHistory.latest(HudHistory.TEMP_C);
		float gc = HudHistory.latest(HudHistory.GC_MS);
		graph(c, gx, gy, gw, gh, HudHistory.FRAME_MS, 50f, EMERALD,
				I18n.get("nitrogenium.editor.graph.frame", fmt(frame, "%.1f")));
		graph(c, gx + gw + 6, gy, gw, gh, HudHistory.TEMP_C, 100f, AMBER,
				Float.isNaN(temp) ? I18n.get("nitrogenium.editor.graph.temp_none") : I18n.get("nitrogenium.editor.graph.temp", fmt(temp, "%.0f")));
		graph(c, gx + 2 * (gw + 6), gy, gw, gh, HudHistory.GC_MS, 100f, VIOLET,
				I18n.get("nitrogenium.editor.graph.gc", fmt(gc, "%.0f")));
	}

	private static String fmt(float v, String pattern) {
		return Float.isNaN(v) ? "—" : String.format(Locale.ROOT, pattern, v);
	}

	/** Compact bar graph of a history series with its label and live value on the left. */
	private void graph(GuiGraphics c, int x, int y, int w, int h, float[] series, float max, int color, String label) {
		rounded(c, x, y, w, h, 0x60000000);
		int labelW = Math.min(w / 2, font.width(label) + 4);
		Gfx.text(c, font, fit(font, label, labelW - 2), x + 2, y + (h - 8) / 2, TEXT, false);
		int bx0 = x + labelW;
		int bars = Math.min(HudHistory.count(), w - labelW - 2);
		for (int i = 0; i < bars; i++) {
			float v = series[HudHistory.index(HudHistory.count() - bars + i)];
			if (Float.isNaN(v)) continue;
			int bh = Math.max(1, Math.round(Math.min(1f, v / max) * (h - 2)));
			c.fill(bx0 + i, y + h - 1 - bh, bx0 + i + 1, y + h - 1, alpha(color, 0xC0));
		}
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
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		return mouseClicked(new MouseButtonEvent(mouseX, mouseY, button), false);
	}

	private boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click.x(), click.y(), click.button())) return true;
		HudLayout.Panel p = panelAt(click.x(), click.y());
		if (p == null) {
			selected = null;
			return false;
		}
		long now = System.currentTimeMillis();
		if (p == lastTapPanel && now - lastTap < 350) {
			resetPanel(p);
			lastTapPanel = null;
			return true;
		}
		lastTap = now;
		lastTapPanel = p;
		int[] r = HudLayout.rect(p);
		dragging = p;
		selected = p;
		grabX = click.x() - r[0];
		grabY = click.y() - r[1];
		shownX = targetX = r[0];
		shownY = targetY = r[1];
		glide = false;
		return true;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double offsetX, double offsetY) {
		return mouseDragged(new MouseButtonEvent(mouseX, mouseY, button), offsetX, offsetY);
	}

	private boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (dragging == null) return super.mouseDragged(click.x(), click.y(), click.button(), offsetX, offsetY);
		int[] r = HudLayout.rect(dragging);
		if (r == null) return true;
		int[] snapped = snapTo(dragging, (int) Math.round(click.x() - grabX), (int) Math.round(click.y() - grabY), r[2], r[3], !altDown);
		targetX = snapped[0];
		targetY = snapped[1];
		glide = true;
		return true;
	}

	/** Snapped on-screen position for a panel of size w×h wanted at (x, y). */
	private int[] snapTo(HudLayout.Panel panel, int x, int y, int w, int h, boolean snap) {
		if (!snap) {
			guideX = guideY = -1;
			return new int[]{Math.max(0, Math.min(width - w, x)), Math.max(0, Math.min(height - h, y))};
		}
		int n = 0;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (p == panel || r == null) continue;
			others[n * 2] = r[0];
			others[n * 2 + 1] = r[2];
			n++;
		}
		HudSnap.snap(axis, x, w, width, others, n, grid);
		int sx = axis.pos;
		guideX = axis.guide;
		n = 0;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (p == panel || r == null) continue;
			others[n * 2] = r[1];
			others[n * 2 + 1] = r[3];
			n++;
		}
		// the graph strip is not a snap target: panels may sit behind it (it goes away with the editor)
		HudSnap.snap(axis, y, h, height, others, n, grid);
		int sy = axis.pos;
		guideY = axis.guide;
		return new int[]{sx, sy};
	}

	/** Stores an on-screen position as fractions of the free space (always inside the window). */
	private void store(HudLayout.Panel p, int x, int y) {
		int[] r = HudLayout.rect(p);
		if (r == null) return;
		double freeW = Math.max(1, width - r[2]);
		double freeH = Math.max(1, height - r[3]);
		double[] pos = NitrogeniumConfig.get().hudPositions[p.ordinal()];
		pos[0] = Math.max(0, Math.min(1, x / freeW));
		pos[1] = Math.max(0, Math.min(1, y / freeH));
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		return mouseReleased(new MouseButtonEvent(mouseX, mouseY, button));
	}

	private boolean mouseReleased(MouseButtonEvent click) {
		if (dragging != null && glide) store(dragging, Math.round(targetX), Math.round(targetY));
		dragging = null;
		glide = false;
		guideX = guideY = -1;
		return super.mouseReleased(click.x(), click.y(), click.button());
	}

	@Override
	public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
		return keyReleased(new KeyEvent(keyCode, scanCode, modifiers));
	}

	private boolean keyReleased(KeyEvent input) {
		int key = input.input();
		if (key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT) altDown = false;
		return super.keyReleased(input.key(), input.scancode(), input.modifiers());
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		return keyPressed(new KeyEvent(keyCode, scanCode, modifiers));
	}

	private boolean keyPressed(KeyEvent input) {
		int key = input.input();
		if (key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT) {
			altDown = true;
			return true;
		}
		if (input.isCycleFocus()) {
			HudLayout.Panel[] all = HudLayout.Panel.values();
			int start = selected == null ? (input.hasShiftDown() ? 0 : all.length - 1) : selected.ordinal();
			for (int i = 1; i <= all.length; i++) {
				HudLayout.Panel p = all[Math.floorMod(start + (input.hasShiftDown() ? -i : i), all.length)];
				if (HudLayout.rect(p) != null) {
					selected = p;
					break;
				}
			}
			return true;
		}
		if (key == GLFW.GLFW_KEY_G) {
			grid = !grid;
			if (gridButton != null) gridButton.setMessage(gridLabel());
			return true;
		}
		if (selected != null && HudLayout.rect(selected) != null) {
			int[] r = HudLayout.rect(selected);
			int step = input.hasShiftDown() ? HudSnap.GRID : 1;
			int dx = input.isLeft() ? -step : input.isRight() ? step : 0;
			int dy = input.isUp() ? -step : input.isDown() ? step : 0;
			if (dx != 0 || dy != 0) {
				int nx = Math.max(0, Math.min(width - r[2], r[0] + dx));
				int ny = Math.max(0, Math.min(height - r[3], r[1] + dy));
				store(selected, nx, ny);
				return true;
			}
			if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
				resetPanel(selected);
				return true;
			}
		}
		return super.keyPressed(input.key(), input.scancode(), input.modifiers());
	}

	@Override
	public void onClose() {
		HudLayout.editing = false;
		NitrogeniumConfig.save();
		if (minecraft != null) minecraft.setScreen(parent);
	}

	@Override
	public void removed() {
		HudLayout.editing = false;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
