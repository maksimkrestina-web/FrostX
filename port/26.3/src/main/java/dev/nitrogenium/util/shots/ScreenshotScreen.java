package dev.nitrogenium.util.shots;

import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.util.IoExecutor;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import com.mojang.blaze3d.platform.InputConstants;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * All screenshots, the newest first. A touch opens one as large as the window: there one goes to the next by the edges, by arrow
 * keys or with a stroke, copies it to the gallery of the phone or deletes it (which asks once).
 */
public final class ScreenshotScreen extends CryoScreen {
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

	private record Shot(Path path, long time, long size) {
	}

	private List<Shot> shots;
	/** Number of the one that is open, -1 for none. */
	private int open = -1;
	private float opened, slide;
	private double scroll, wanted, strokeX;
	private boolean stroke;
	private long asked;
	private CryoButton save, delete, folder, back;
	private final long[] clock = new long[1];

	public ScreenshotScreen(Screen parent) {
		super(Component.translatable("nitrogenium.shots.title"), parent);
	}

	private Path place() {
		return new File(minecraft.gameDirectory, "screenshots").toPath();
	}

	private static boolean phone() {
		return EnvironmentDetector.get().android();
	}

	@Override
	protected void init() {
		if (shots == null) list();
		int y = height - 26, bw = Math.min(120, (width - 20) / 3);
		folder = addRenderableWidget(new CryoButton(width / 2 - bw - 2, y, bw, 20, Component.translatable(phone() ? "nitrogenium.shots.refresh" : "nitrogenium.shots.open_folder"), b -> {
			if (phone()) list();
			else com.mojang.blaze3d.Blaze3D.openPath(place());
		}));
		save = addRenderableWidget(new CryoButton(width / 2 - bw * 3 / 2 - 4, y, bw, 20, Component.translatable("nitrogenium.shots.to_gallery"), b -> {
			Path p = shots.get(open).path;
			IoExecutor.submit(() -> {
				boolean ok = Shots.copy(p);
				minecraft.execute(() -> b.setMessage(Component.translatable(ok ? "nitrogenium.shots.in_gallery" : "nitrogenium.screenshot.no_access")));
			});
		}));
		delete = addRenderableWidget(new CryoButton(width / 2 - bw / 2, y, bw, 20, Component.translatable("nitrogenium.waypoint.delete"), b -> delete()).danger());
		back = addRenderableWidget(new CryoButton(width / 2 + 2, y, bw, 20, Component.translatable("gui.done"), b -> {
			if (open >= 0) open(-1);
			else super.onClose();
		}).primary());
		open(open);
	}

	/** Which buttons there are. */
	private void open(int i) {
		if (i >= 0 && open >= 0) slide = i > open ? 1f : -1f;
		open = shots == null || i >= shots.size() ? -1 : i;
		asked = 0;
		boolean one = open >= 0;
		int bw = back.getWidth();
		Ui.show(folder, !one);
		Ui.show(delete, one);
		Ui.show(save, one && phone());
		save.setMessage(Component.translatable("nitrogenium.shots.to_gallery"));
		delete.setMessage(Component.translatable("nitrogenium.waypoint.delete"));
		delete.setX(Ui.shown(save) ? width / 2 - bw / 2 : width / 2 - bw - 2);
		back.setX(Ui.shown(save) ? width / 2 + bw / 2 + 4 : width / 2 + 2);
		back.setMessage(Component.translatable(one ? "gui.back" : "gui.done"));
	}

	private void list() {
		Path from = place();
		IoExecutor.submit(() -> {
			List<Shot> found = new ArrayList<>();
			File[] files = from.toFile().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png"));
			if (files != null) for (File f : files) found.add(new Shot(f.toPath(), f.lastModified(), f.length()));
			found.sort(Comparator.comparingLong(Shot::time).reversed());
			minecraft.execute(() -> {
				shots = found;
				if (open >= found.size()) open(-1);
			});
		});
	}

	private void delete() {
		if (open < 0) return;
		long now = System.currentTimeMillis();
		if (now - asked > 3000) {
			asked = now;
			delete.setMessage(Component.translatable("nitrogenium.waypoint.delete_confirm"));
			return;
		}
		Shot s = shots.get(open);
		Thumbs.forget(minecraft, s.path, s.time);
		shots = new ArrayList<>(shots);
		shots.remove(open);
		open(shots.isEmpty() ? -1 : Math.min(open, shots.size() - 1));
		IoExecutor.submit(() -> {
			try {
				Files.deleteIfExists(s.path);
			} catch (IOException e) {
				minecraft.execute(this::list);
			}
		});
	}

	@Override
	public void tick() {
		super.tick();
		if (asked == 0 || System.currentTimeMillis() - asked < 3000) return;
		asked = 0;
		delete.setMessage(Component.translatable("nitrogenium.waypoint.delete"));
	}

	// ---------------------------------------------------------------- places

	private int columns() {
		return Math.max(2, (width - 16) / 130);
	}

	private int cell() {
		return (width - 16 + 6) / columns() - 6;
	}

	private int row() {
		return cell() * 9 / 16 + 6;
	}

	private int top() {
		return HEADER + 6;
	}

	private int bottom() {
		return height - 32;
	}

	private int most() {
		int n = shots == null ? 0 : shots.size();
		return Math.max(0, (n + columns() - 1) / columns() * row() - (bottom() - top()));
	}

	private int at(double x, double y) {
		if (shots == null || y < top() || y >= bottom()) return -1;
		int i = (int) Math.floor((x - 8) / (cell() + 6)), j = (int) Math.floor((y - top() + scroll) / row());
		if (i < 0 || i >= columns() || x - 8 - i * (cell() + 6) >= cell() || y - top() + scroll - j * row() >= row() - 6) return -1;
		int n = j * columns() + i;
		return n >= 0 && n < shots.size() ? n : -1;
	}

	@Override
	protected void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta) {
		float dt = CryoTheme.frameDelta(clock);
		scroll = CryoTheme.approach((float) scroll, (float) wanted, 20f, dt);
		opened = CryoTheme.approach(opened, open >= 0 ? 1f : 0f, 16f, dt);
		slide = CryoTheme.approach(slide, 0f, 14f, dt);
		Thumbs.pump(minecraft, 3);
		if (shots == null || shots.isEmpty()) {
			panel(c, 12, top(), width - 24, 30);
			Ui.centered(c, font, Component.translatable(shots == null ? "nitrogenium.shots.loading" : "nitrogenium.shots.empty"), width / 2, top() + 11, CryoTheme.TEXT_DIM);
			return;
		}
		if (opened < 0.99f) grid(c, mouseX, mouseY);
		if (open >= 0) one(c, mouseX, mouseY);
	}

	private void grid(GuiGraphicsExtractor c, int mouseX, int mouseY) {
		int cell = cell(), ch = cell * 9 / 16, over = open >= 0 ? -1 : at(mouseX, mouseY);
		c.enableScissor(0, top(), width, bottom());
		for (int i = 0; i < shots.size(); i++) {
			int x = 8 + i % columns() * (cell + 6), y = top() + i / columns() * row() - (int) Math.round(scroll);
			if (y + ch < top() || y > bottom()) continue;
			picture(c, shots.get(i), Thumbs.SMALL, x, y, cell, ch, true);
			if (i == over) {
				c.fill(x + 1, y + ch - 13, x + cell - 1, y + ch - 1, 0xB0000000 | CryoTheme.OBSIDIAN & 0xffffff);
				Ui.text(c, font, DATE.format(Instant.ofEpochMilli(shots.get(i).time)), x + 5, y + ch - 11, CryoTheme.TEXT, false);
			}
			CryoTheme.outline(c, x, y, cell, ch, i == over ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
		}
		c.disableScissor();
	}

	/** Fits it into a place; {@code fill} cuts off what is too much, else all of it is seen. */
	private void picture(GuiGraphicsExtractor c, Shot s, int size, int x, int y, int w, int h, boolean fill) {
		if (fill) CryoTheme.rounded(c, x, y, w, h, 0xFF0A0F16);
		Thumbs.Thumb t = Thumbs.get(s.path, s.time, size);
		// the small one will do until the large one has come
		if (t == null && size != Thumbs.SMALL) t = Thumbs.get(s.path, s.time, Thumbs.SMALL);
		if (t == null) {
			Ui.centered(c, font, Thumbs.broken(s.path, s.time, size) ? "?" : "\u2026", x + w / 2, y + h / 2 - 4, CryoTheme.TEXT_MUTED);
			return;
		}
		float k = Math.min((w - 2f) / t.width(), (h - 2f) / t.height());
		int pw = Math.max(1, Math.round(t.width() * k)), ph = Math.max(1, Math.round(t.height() * k));
		Ui.picture(c, t.id(), x + (w - pw) / 2, y + (h - ph) / 2, pw, ph, t.width(), t.height());
	}

	private void one(GuiGraphicsExtractor c, int mouseX, int mouseY) {
		Shot s = shots.get(open);
		c.fill(0, HEADER, width, height, Math.round(235 * opened) << 24 | CryoTheme.OBSIDIAN & 0xffffff);
		int x = 8 + Math.round(slide * width * 0.25f), y = HEADER + 4, h = bottom() - y - 14;
		picture(c, s, Thumbs.LARGE, x, y, width - 16, h, false);
		// what is there instead of words: the edges lead to the next
		if (open > 0) edge(c, Glyph.DOWN, 8, y + h / 2, mouseX < 40 && mouseY > y && mouseY < y + h, 1.5708f);
		if (open < shots.size() - 1) edge(c, Glyph.DOWN, width - 8 - 18, y + h / 2, mouseX > width - 40 && mouseY > y && mouseY < y + h, -1.5708f);
		String text = open + 1 + " / " + shots.size() + "   \u00b7   " + DATE.format(Instant.ofEpochMilli(s.time)) + "   \u00b7   " + String.format(Locale.ROOT, "%.1f MB", s.size / 1048576.0);
		Ui.centered(c, font, CryoTheme.fit(font, text, width - 16), width / 2, bottom() - 10, CryoTheme.TEXT_DIM);
	}

	private static void edge(GuiGraphicsExtractor c, Glyph g, int x, int y, boolean over, float turn) {
		CryoTheme.glass(c, x, y - 14, 18, 28, over ? CryoTheme.PANEL_HOVER : CryoTheme.PANEL, over ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
		Ui.push(c);
		Ui.move(c, x + 9f, y);
		Ui.turn(c, turn);
		g.draw(c, -4, -6, over ? 0xFFFFFFFF : CryoTheme.ICE);
		Ui.pop(c);
	}

	// ---------------------------------------------------------------- hands

	private void go(int by) {
		if (open >= 0 && open + by >= 0 && open + by < shots.size()) open(open + by);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		stroke = true;
		strokeX = click.x();
		moved = 0;
		return true;
	}

	private double moved;

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		moved += Math.abs(dx) + Math.abs(dy);
		if (open < 0) {
			wanted = scroll = Math.max(0, Math.min(most(), wanted - dy));
			return true;
		}
		if (stroke && Math.abs(click.x() - strokeX) > width * 0.12) {
			stroke = false;
			go(click.x() < strokeX ? 1 : -1);
		}
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		boolean was = stroke;
		stroke = false;
		if (was && moved < 5 && click.y() < bottom() && click.y() > HEADER) {
			if (open < 0) {
				int i = at(click.x(), click.y());
				if (i >= 0) open(i);
			} else if (click.x() < 40) go(-1);
			else if (click.x() > width - 40) go(1);
			else open(-1);
		}
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sideways, double lines) {
		if (open >= 0) go(lines < 0 ? 1 : -1);
		else wanted = Math.max(0, Math.min(most(), wanted - lines * row()));
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent key) {
		if (open >= 0) {
			if (key.isLeft() || key.isRight()) {
				go(key.isRight() ? 1 : -1);
				return true;
			}
			if (key.key() == InputConstants.KEY_DELETE) {
				delete();
				return true;
			}
		}
		return super.keyPressed(key);
	}

	@Override
	public void onClose() {
		if (open >= 0) open(-1);
		else super.onClose();
	}
}
