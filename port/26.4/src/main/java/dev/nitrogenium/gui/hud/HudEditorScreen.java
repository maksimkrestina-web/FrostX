package dev.nitrogenium.gui.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Predicate;

/**
 * Where the panels are, how large and which of them there are at all. The world goes on behind it, with the panels as they will be.
 * One takes a panel and puts it elsewhere; it holds on to the edges and the middle of the screen and to the other panels, and a
 * line shows to what (Alt: to nothing). A second touch sends it back to its own place. The buttons below switch the panels on and
 * off and are out of the way while one is being moved. Tab and the arrow keys do the same without a mouse.
 */
public final class HudEditorScreen extends Screen {
	private record Kind(HudLayout.Panel panel, Glyph sign, Predicate<NitrogeniumConfig> is, BiConsumer<NitrogeniumConfig, Boolean> turn) {
	}

	private static final Kind[] KINDS = {
			new Kind(HudLayout.Panel.TELEMETRY, Glyph.CHART, c -> c.telemetryHud, (c, on) -> c.telemetryHud = on),
			new Kind(HudLayout.Panel.INFO, Glyph.PIN, c -> c.infoHud, (c, on) -> c.infoHud = on),
			new Kind(HudLayout.Panel.LOOK_AT, Glyph.EYE, c -> c.lookAtHud, (c, on) -> c.lookAtHud = on),
			new Kind(HudLayout.Panel.DURABILITY, Glyph.SHIELD, c -> c.durabilityHud, (c, on) -> c.durabilityHud = on),
			new Kind(HudLayout.Panel.EFFECTS, Glyph.STAR, c -> c.effectsHud, (c, on) -> c.effectsHud = on),
			new Kind(HudLayout.Panel.MINIMAP, Glyph.MAP, c -> c.minimap, (c, on) -> c.minimap = on),
			new Kind(HudLayout.Panel.COMPASS, Glyph.COMPASS, c -> c.compassBar, (c, on) -> c.compassBar = on),
			new Kind(HudLayout.Panel.PICKUPS, Glyph.BAG, c -> c.pickupLog, (c, on) -> c.pickupLog = on),
			new Kind(HudLayout.Panel.FLIGHT, Glyph.WINGS, c -> c.flightHud, (c, on) -> c.flightHud = on),
			new Kind(HudLayout.Panel.KEYS, Glyph.MOUSE, c -> c.keysHud, (c, on) -> c.keysHud = on)};

	private static boolean grid;
	private final Screen parent;
	private HudLayout.Panel held, chosen, tapped;
	private double grabX, grabY;
	private long tappedAt;
	private float x, y, toX, toY, tray = 1f, line;
	private boolean moving, free;
	private int guideX = -1, guideY = -1;
	private final HudSnap.Axis axis = new HudSnap.Axis();
	private final int[] others = new int[HudLayout.Panel.values().length * 2];
	private final List<CryoButton> buttons = new ArrayList<>();
	private int sizeX, clearX, rowY;
	private final long[] clock = new long[1];

	public HudEditorScreen(Screen parent) {
		super(Component.translatable("nitrogenium.editor.title"));
		this.parent = parent;
	}

	private static NitrogeniumConfig cfg() {
		return NitrogeniumConfig.get();
	}

	private static Component name(HudLayout.Panel p) {
		return Component.translatable("nitrogenium.editor.panel." + p.name().toLowerCase(Locale.ROOT));
	}

	// ---------------------------------------------------------------- buttons

	private CryoButton button(CryoButton b) {
		buttons.add(b);
		return addRenderableWidget(b);
	}

	@Override
	protected void init() {
		HudLayout.editing = true;
		buttons.clear();
		int at = (width - KINDS.length * 23 + 3) / 2, top = height - 48;
		for (Kind k : KINDS) {
			button(new CryoButton(at, top, 20, 20, name(k.panel), b -> {
				k.turn.accept(cfg(), !k.is.test(cfg()));
				b.lit(k.is.test(cfg()));
			}).sign(k.sign).lit(k.is.test(cfg())).tooltip(name(k.panel)));
			at += 23;
		}
		rowY = height - 24;
		int wide = Math.min(76, (width - 12 - 2 * 84 - 24 - 9) / 2);
		at = (width - (2 * 84 + 24 + 3 * 3 + 2 * wide)) / 2;
		sizeX = at;
		stepper(at, "nitrogenium.option.hud_scale", v -> cfg().hudScale = Math.max(0.5, Math.min(1.5, Math.round((cfg().hudScale + v) * 20) / 20.0)));
		at += 84;
		clearX = at;
		stepper(at, "nitrogenium.option.hud_opacity", v -> cfg().hudOpacity = Math.max(0, Math.min(1, Math.round((cfg().hudOpacity + v * 2) * 20) / 20.0)));
		at += 84;
		button(new CryoButton(at, rowY, 20, 20, Component.translatable("nitrogenium.editor.grid"), b -> {
			grid = !grid;
			b.lit(grid);
		}).sign(Glyph.GRID).lit(grid).tooltip(Component.translatable("nitrogenium.editor.grid")));
		at += 23;
		button(new CryoButton(at, rowY, wide, 20, Component.translatable("nitrogenium.editor.reset"), b -> {
			for (double[] p : cfg().hudPositions) p[0] = p[1] = -1;
		}).danger());
		button(new CryoButton(at + wide + 3, rowY, wide, 20, Component.translatable("gui.done"), b -> onClose()).primary());
	}

	/** Minus and plus with a number between them. */
	private void stepper(int x, String text, DoubleUnaryOperator change) {
		Component t = Component.translatable(text);
		button(new CryoButton(x, rowY, 18, 20, t, b -> change.applyAsDouble(-0.05)).sign(Glyph.MINUS).tooltip(t));
		button(new CryoButton(x + 62, rowY, 18, 20, t, b -> change.applyAsDouble(0.05)).sign(Glyph.PLUS).tooltip(t));
	}

	private void number(GuiGraphicsExtractor c, int x, Glyph sign, double v) {
		CryoTheme.glass(c, x + 19, rowY, 42, 20, CryoTheme.PANEL, CryoTheme.BORDER);
		sign.draw(c, x + 23, rowY + 6, CryoTheme.ICE);
		String s = Math.round(v * 100) + "%";
		Ui.text(c, font, s, x + 58 - font.width(s), rowY + 6, CryoTheme.TEXT, false);
	}

	// ---------------------------------------------------------------- picture

	@Override
	public void extractBackground(GuiGraphicsExtractor c) {
		int mouseX = c.mouseX(), mouseY = c.mouseY();
		float delta = c.partialTicks();
		// nothing in front of the world: it is what the panels are arranged over
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor c) {
		int mouseX = c.mouseX(), mouseY = c.mouseY();
		float delta = c.partialTicks();
		float dt = CryoTheme.frameDelta(clock);
		if (held != null && moving) {
			x = CryoTheme.approach(x, toX, 28f, dt);
			y = CryoTheme.approach(y, toY, 28f, dt);
			put(held, Math.round(x), Math.round(y));
		}
		tray = CryoTheme.approach(tray, held != null && moving ? 0f : 1f, 16f, dt);
		line = CryoTheme.approach(line, held != null && (guideX >= 0 || guideY >= 0) ? 1f : 0f, 18f, dt);
		if (grid) for (int gx = HudSnap.GRID; gx < width; gx += HudSnap.GRID) for (int gy = HudSnap.GRID; gy < height; gy += HudSnap.GRID) c.fill(gx, gy, gx + 1, gy + 1, 0x38E0F2FE);
		if (line > 0.02f) {
			int col = CryoTheme.withAlpha(CryoTheme.ICE, 0.8f * line);
			if (guideX >= 0) CryoTheme.dashedV(c, Math.min(width - 1, guideX), 0, height, col);
			if (guideY >= 0) CryoTheme.dashedH(c, 0, width, Math.min(height - 1, guideY), col);
		}
		HudLayout.Panel over = held != null ? held : overTray(mouseY) ? null : at(mouseX, mouseY);
		boolean any = false;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (r == null) continue;
			any = true;
			frame(c, r, p == held || p == chosen ? CryoTheme.ICE : p == over ? 0xFFFFFFFF : 0x90E0F2FE, HudLayout.isCustom(p));
			if (p != over && p != chosen) continue;
			String text = name(p).getString() + (p == held ? "   " + r[0] + ", " + r[1] : "");
			int w = font.width(text) + 8, tx = Math.max(1, Math.min(width - w - 1, r[0] - 2)), ty = r[1] > 16 ? r[1] - 15 : r[1] + r[3] + 4;
			CryoTheme.glass(c, tx, ty, w, 12, CryoTheme.OBSIDIAN, CryoTheme.BORDER);
			Ui.text(c, font, text, tx + 4, ty + 2, CryoTheme.TEXT, false);
		}
		boolean there = tray > 0.5f;
		for (CryoButton b : buttons) Ui.show(b, there);
		if (there) {
			int dark = CryoTheme.OBSIDIAN & 0xffffff;
			c.fillGradient(0, height - 84, width, height - 64, dark, 0xD8000000 | dark);
			c.fill(0, height - 64, width, height, 0xD8000000 | dark);
			Ui.centered(c, font, Component.translatable(any ? "nitrogenium.editor.hint" : "nitrogenium.editor.none"), width / 2, height - 60, CryoTheme.TEXT_DIM);
			number(c, sizeX, Glyph.SEARCH, cfg().hudScale);
			number(c, clearX, Glyph.BULB, cfg().hudOpacity);
		}
		super.extractRenderState(c);
	}

	private boolean overTray(double y) {
		return tray > 0.5f && y > height - 50;
	}

	/** Corners, and lines between them if the panel has a place of its own. */
	private static void frame(GuiGraphicsExtractor c, int[] r, int color, boolean own) {
		int x0 = r[0] - 2, y0 = r[1] - 2, x1 = r[0] + r[2] + 2, y1 = r[1] + r[3] + 2, l = Math.max(3, Math.min(7, Math.min(r[2], r[3]) / 3));
		if (own) CryoTheme.outline(c, x0, y0, x1 - x0, y1 - y0, CryoTheme.alpha(color, 0x48));
		for (int i = 0; i < 4; i++) {
			boolean right = (i & 1) != 0, low = (i & 2) != 0;
			c.fill(right ? x1 - l : x0, low ? y1 - 1 : y0, right ? x1 : x0 + l, low ? y1 : y0 + 1, color);
			c.fill(right ? x1 - 1 : x0, low ? y1 - l : y0, right ? x1 : x0 + 1, low ? y1 : y0 + l, color);
		}
	}

	// ---------------------------------------------------------------- hands

	private static HudLayout.Panel at(double x, double y) {
		HudLayout.Panel found = null;
		for (HudLayout.Panel p : HudLayout.Panel.values()) {
			int[] r = HudLayout.rect(p);
			if (r != null && x >= r[0] - 3 && x < r[0] + r[2] + 3 && y >= r[1] - 3 && y < r[1] + r[3] + 3) found = p;
		}
		return found;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		HudLayout.Panel p = overTray(click.y()) ? null : at(click.x(), click.y());
		chosen = held = p;
		moving = false;
		if (p == null) return false;
		long now = System.currentTimeMillis();
		if (p == tapped && now - tappedAt < 350) {
			back(p);
			held = tapped = null;
			return true;
		}
		tapped = p;
		tappedAt = now;
		int[] r = HudLayout.rect(p);
		grabX = click.x() - r[0];
		grabY = click.y() - r[1];
		x = toX = r[0];
		y = toY = r[1];
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		int[] r = held == null ? null : HudLayout.rect(held);
		if (r == null) return super.mouseDragged(click, dx, dy);
		double nx = click.x() - grabX, ny = click.y() - grabY;
		// a finger is never quite still
		if (!moving && Math.abs(nx - r[0]) + Math.abs(ny - r[1]) < 3) return true;
		moving = true;
		toX = hold((int) Math.round(nx), r[2], width, 0);
		toY = hold((int) Math.round(ny), r[3], height, 1);
		return true;
	}

	/** Where it goes along one direction, and the line it holds on to. */
	private int hold(int at, int size, int all, int side) {
		int guide = -1;
		if (free) at = Math.max(0, Math.min(all - size, at));
		else {
			int n = 0;
			for (HudLayout.Panel p : HudLayout.Panel.values()) {
				int[] r = HudLayout.rect(p);
				if (p == held || r == null) continue;
				others[n * 2] = r[side];
				others[n * 2 + 1] = r[side + 2];
				n++;
			}
			HudSnap.snap(axis, at, size, all, others, n, grid);
			at = axis.pos;
			guide = axis.guide;
		}
		if (side == 0) guideX = guide;
		else guideY = guide;
		return at;
	}

	/** Kept as a part of the room that is left, so that it stays inside a smaller window too. */
	private void put(HudLayout.Panel p, int x, int y) {
		int[] r = HudLayout.rect(p);
		if (r == null) return;
		double[] at = cfg().hudPositions[p.ordinal()];
		at[0] = Math.max(0, Math.min(1, x / (double) Math.max(1, width - r[2])));
		at[1] = Math.max(0, Math.min(1, y / (double) Math.max(1, height - r[3])));
	}

	private static void back(HudLayout.Panel p) {
		double[] at = cfg().hudPositions[p.ordinal()];
		at[0] = at[1] = -1;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		if (held != null && moving) put(held, Math.round(toX), Math.round(toY));
		held = null;
		moving = false;
		guideX = guideY = -1;
		return super.mouseReleased(click);
	}

	@Override
	public boolean keyReleased(KeyEvent key) {
		if (key.key() == InputConstants.KEY_LALT || key.key() == InputConstants.KEY_RALT) free = false;
		return super.keyReleased(key);
	}

	@Override
	public boolean keyPressed(KeyEvent key) {
		int k = key.key();
		if (k == InputConstants.KEY_LALT || k == InputConstants.KEY_RALT) return free = true;
		if (k == InputConstants.KEY_TAB) {
			HudLayout.Panel[] all = HudLayout.Panel.values();
			int by = key.hasShiftDown() ? -1 : 1, from = chosen == null ? by > 0 ? -1 : 0 : chosen.ordinal();
			for (int i = 1; i <= all.length; i++) {
				HudLayout.Panel p = all[Math.floorMod(from + by * i, all.length)];
				if (HudLayout.rect(p) == null) continue;
				chosen = p;
				break;
			}
			return true;
		}
		int[] r = chosen == null ? null : HudLayout.rect(chosen);
		if (r != null) {
			int by = key.hasShiftDown() ? HudSnap.GRID : 1, dx = key.isLeft() ? -by : key.isRight() ? by : 0, dy = key.isUp() ? -by : key.isDown() ? by : 0;
			if (dx != 0 || dy != 0) {
				put(chosen, r[0] + dx, r[1] + dy);
				return true;
			}
			if (k == InputConstants.KEY_DELETE || k == InputConstants.KEY_BACKSPACE) {
				back(chosen);
				return true;
			}
		}
		return super.keyPressed(key);
	}

	@Override
	public void onClose() {
		if (minecraft != null) minecraft.gui.setScreen(parent);
	}

	@Override
	public void removed() {
		HudLayout.editing = false;
		NitrogeniumConfig.save();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
