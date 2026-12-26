package dev.nitrogenium.film;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/** Where a film is planned, and where one watches it being made. */
public final class FilmScreen extends CryoScreen {
	private static final int ROW = 24;
	private static final int[] LINES = {720, 1080, 1440};
	private static final String[] SHAPES = {"16:9", "9:16", "1:1"};

	private Film.State shown = Film.State.OFF;
	private Component had;

	public FilmScreen(Screen parent) {
		super(Component.translatable("nitrogenium.film.title"), parent);
		Film.stopRecording();
	}

	private int left() {
		return Math.max(6, (width - 420) / 2);
	}

	private int wide() {
		return width - 2 * left();
	}

	private static Component word(String key, Object... a) {
		return Component.translatable("nitrogenium.film." + key, a);
	}

	/** One of so many in a row. */
	private CryoButton button(int place, int of, int y, Component text, Runnable action) {
		int w = (wide() - (of - 1) * 4) / of;
		return addRenderableWidget(new CryoButton(left() + place * (w + 4), y, w, 20, text, b -> action.run()));
	}

	@Override
	protected void init() {
		shown = Film.state();
		had = Film.result();
		if (Film.busy()) {
			if (shown == Film.State.PREVIEW) {
				addRenderableWidget(new CryoButton(width / 2 - 50, height - 26, 100, 20, word("stop"), b -> Film.stop(minecraft, false)));
			} else if (shown == Film.State.SHOOTS) {
				button(0, 2, height - 25, word("enough"), () -> Film.stop(minecraft, false));
				button(1, 2, height - 25, word("drop"), () -> Film.stop(minecraft, true));
			}
			return;
		}
		boolean can = Film.possible(minecraft), way = !Film.TRACK.empty();
		Film.Wish w = Film.WISH;
		int y = HEADER + 20;
		button(0, 2, y, word("record"), () -> Film.record(minecraft)).active = can;
		button(1, 2, y, word("point"), () -> {
			Film.setPoint(minecraft);
			rebuildWidgets();
		}).active = can;
		y += ROW;
		button(0, 2, y, word("undo"), () -> {
			Film.TRACK.removeLast();
			rebuildWidgets();
		}).active = way && !Film.TRACK.flown();
		button(1, 2, y, word("clear"), () -> {
			Film.TRACK.clear();
			rebuildWidgets();
		}).active = way;
		y += ROW + 6;
		int side = 24;
		addRenderableWidget(new CryoButton(left(), y, side, 20, Component.literal("\u2212"), b -> longer(-1)));
		addRenderableWidget(new CryoButton(left() + (wide() - 4) / 2 - side, y, side, 20, Component.literal("+"), b -> longer(1)));
		button(1, 2, y, Component.literal(w.lines + "p \u00b7 " + SHAPES[w.shape]), () -> {
			int i = 0;
			while (LINES[i] != w.lines) i++;
			if (++i == LINES.length) {
				i = 0;
				w.shape = (w.shape + 1) % SHAPES.length;
			}
			w.lines = LINES[i];
			rebuildWidgets();
		});
		y += ROW;
		button(0, 2, y, word("rate", w.rate), () -> {
			w.rate = w.rate == 30 ? 60 : 30;
			rebuildWidgets();
		});
		button(1, 2, y, word(w.ultra ? "ultra_on" : "ultra_off"), () -> {
			w.ultra = !w.ultra;
			rebuildWidgets();
		}).tooltip(word("ultra_desc"));
		y += ROW + 6;
		button(0, 2, y, word("preview"), () -> {
			Film.preview(minecraft);
			rebuildWidgets();
		}).active = can && way;
		button(1, 2, y, word("shoot"), () -> {
			Film.shoot(minecraft);
			rebuildWidgets();
		}).primary().active = can && way;
		if (Film.made() != null && !dev.nitrogenium.core.detect.EnvironmentDetector.get().android()) {
			addRenderableWidget(new CryoButton(right() - 90, height - 22, 90, 18, word("folder"), b -> Util.getPlatform().openPath(Film.made().getParent())));
		}
	}

	private int right() {
		return width - left();
	}

	private void longer(int way) {
		int s = Film.WISH.seconds, by = s + (way < 0 ? -1 : 0) >= 30 ? 10 : s + (way < 0 ? -1 : 0) >= 10 ? 5 : 1;
		Film.WISH.seconds = Math.max(2, Math.min(120, s + way * by));
	}

	@Override
	public void renderBackground(GuiGraphics c, int mouseX, int mouseY, float delta) {
		if (Film.state() != Film.State.PREVIEW && Film.state() != Film.State.STARTS) super.renderBackground(c, mouseX, mouseY, delta);
	}

	@Override
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		if (Film.busy()) watch(c);
		else plan(c);
	}

	@Override
	public void render(GuiGraphics c, int mouseX, int mouseY, float delta) {
		if (shown != Film.state() || had != Film.result()) rebuildWidgets();
		super.render(c, mouseX, mouseY, delta);
	}

	private void line(GuiGraphics c, Component text, int y, int color) {
		Ui.text(c, font, CryoTheme.fit(font, text.getString(), wide()), left(), y, color, false);
	}

	private void plan(GuiGraphics c) {
		Component state;
		if (!Film.possible(minecraft)) state = word("alone");
		else if (Film.TRACK.empty()) state = word("empty");
		else if (Film.TRACK.flown()) state = word("flight", String.format(java.util.Locale.ROOT, "%.1f", Film.TRACK.seconds()), Math.round(Film.TRACK.length()));
		else state = word("points", Film.TRACK.size(), Math.round(Film.TRACK.length()));
		line(c, state, HEADER + 7, Film.possible(minecraft) ? CryoTheme.TEXT_DIM : CryoTheme.AMBER);
		int y = HEADER + 20 + 2 * ROW + 6;
		Ui.centered(c, font, word("length", Film.WISH.seconds), left() + (wide() - 4) / 4, y + 6, CryoTheme.TEXT);
		y += 3 * ROW + 6;
		Component r = Film.result();
		line(c, r != null ? r : word("size", Film.WISH.pictures(), Film.WISH.width(), Film.WISH.height()), y, r != null ? CryoTheme.ICE : CryoTheme.TEXT_MUTED);
	}

	private void watch(GuiGraphics c) {
		int bottom = height - 30, all = Film.WISH.pictures(), done = Math.min(all, Film.done());
		line(c, word("done_of", done, all), bottom - 22, CryoTheme.TEXT);
		Component more = !Film.waits().isEmpty() ? word("waits_" + Film.waits()) : Film.left() < 0 ? word("begins") : word("left", Film.left() / 60, String.format(java.util.Locale.ROOT, "%02d", Film.left() % 60));
		String s = more.getString();
		Ui.text(c, font, s, right() - font.width(s), bottom - 22, CryoTheme.TEXT_DIM, false);
		c.fill(left(), bottom - 10, right(), bottom - 6, CryoTheme.SLATE_DARK);
		c.fill(left(), bottom - 10, left() + (int) ((long) wide() * done / all), bottom - 6, CryoTheme.CYAN);
		if (Film.state() != Film.State.SHOOTS) return;
		int h = bottom - 28 - HEADER - 6, w = h * Film.WISH.width() / Film.WISH.height();
		if (w > wide()) {
			w = wide();
			h = w * Film.WISH.height() / Film.WISH.width();
		}
		int x = (width - w) / 2, y = HEADER + 5;
		c.fill(x - 1, y - 1, x + w + 1, y + h + 1, CryoTheme.BORDER);
		Ui.drawn(c, Film.PICTURE, x, y, w, h);
	}

	@Override
	public boolean isPauseScreen() {
		return !Film.busy();
	}

	@Override
	public void onClose() {
		if (Film.busy()) Film.stop(minecraft, Film.state() == Film.State.SHOOTS);
		else super.onClose();
	}
}
