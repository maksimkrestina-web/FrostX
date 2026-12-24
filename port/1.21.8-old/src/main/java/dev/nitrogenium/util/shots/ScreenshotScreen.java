package dev.nitrogenium.util.shots;

import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.IoExecutor;
import dev.nitrogenium.util.ScreenshotGallery;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import dev.nitrogenium.compat.input.KeyEvent;
import dev.nitrogenium.compat.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.Util;
import org.lwjgl.glfw.GLFW;

import java.io.File;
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
 * Screenshot gallery: a grid of thumbnails (newest first), decoded in the background and kept in
 * {@link ThumbnailCache}. Tap one to select it; then copy it to the phone gallery (Android), open
 * the folder (PC) or delete it. Deleting asks once more: the button turns into a confirmation for
 * three seconds. The folder is listed off the game thread too.
 */
public final class ScreenshotScreen extends CryoScreen {
	private static final long CONFIRM_MS = 3000;
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault());

	private record Shot(Path path, long modified, long size) {
	}

	private volatile List<Shot> shots;
	private Shot selected;
	private double scroll;
	private long confirmUntil;
	private CryoButton copy, open, delete;
	private final long[] lastNanos = new long[1];

	public ScreenshotScreen(Screen parent) {
		super(Component.translatable("nitrogenium.shots.title"), parent);
	}

	private Path folder() {
		return new File(minecraft.gameDirectory, "screenshots").toPath();
	}

	@Override
	protected void init() {
		if (shots == null) list();
		int bw = Math.max(60, Math.min(100, (width - 24) / 4));
		int y = height - 26;
		int x = width / 2 - (bw * 4 + 12) / 2;
		boolean android = EnvironmentDetector.get().android();
		copy = addRenderableWidget(new CryoButton(x, y, bw, 20, Component.translatable(android ? "nitrogenium.shots.to_gallery" : "nitrogenium.shots.open_folder"), b -> {
			if (android) {
				if (selected == null) return;
				Path p = selected.path();
				IoExecutor.submit(() -> {
					boolean ok = ScreenshotGallery.copy(p);
					minecraft.execute(() -> status(ok ? "nitrogenium.screenshot.gallery" : "nitrogenium.screenshot.no_access"));
				});
			} else {
				Util.getPlatform().openPath(folder());
			}
		}));
		open = addRenderableWidget(new CryoButton(x + bw + 4, y, bw, 20, Component.translatable("nitrogenium.shots.refresh"), b -> list()));
		delete = addRenderableWidget(new CryoButton(x + 2 * (bw + 4), y, bw, 20, Component.translatable("nitrogenium.waypoint.delete"), b -> deleteSelected()).danger());
		addRenderableWidget(new CryoButton(x + 3 * (bw + 4), y, bw, 20, Component.translatable("gui.done"), b -> onClose()).primary());
		updateButtons();
	}

	/** Lists the folder in the background, newest first. */
	private void list() {
		Path dir = folder();
		IoExecutor.submit(() -> {
			List<Shot> found = new ArrayList<>();
			File[] files = dir.toFile().listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".png"));
			if (files != null) {
				for (File f : files) found.add(new Shot(f.toPath(), f.lastModified(), f.length()));
			}
			found.sort(Comparator.comparingLong(Shot::modified).reversed());
			minecraft.execute(() -> {
				shots = found;
				if (selected != null && !found.contains(selected)) selected = null;
				updateButtons();
			});
		});
	}

	private void deleteSelected() {
		if (selected == null) return;
		long now = System.currentTimeMillis();
		if (now > confirmUntil) {
			confirmUntil = now + CONFIRM_MS;
			updateButtons();
			return;
		}
		Shot s = selected;
		selected = null;
		confirmUntil = 0;
		ThumbnailCache.forget(minecraft, s.path(), s.modified());
		List<Shot> current = shots;
		if (current != null) {
			List<Shot> next = new ArrayList<>(current);
			next.remove(s);
			shots = next;
		}
		IoExecutor.submit(() -> {
			try {
				Files.deleteIfExists(s.path());
			} catch (Exception e) {
				minecraft.execute(() -> {
					status("nitrogenium.shots.delete_failed");
					list();
				});
			}
		});
		updateButtons();
	}

	private void status(String key) {
		if (minecraft.gui != null) minecraft.gui.setOverlayMessage(Component.translatable(key), false);
	}

	private void updateButtons() {
		if (copy == null) return;
		boolean has = selected != null;
		copy.active = has || !EnvironmentDetector.get().android();
		delete.active = has;
		boolean confirming = has && System.currentTimeMillis() <= confirmUntil;
		delete.setMessage(Component.translatable(confirming ? "nitrogenium.waypoint.delete_confirm" : "nitrogenium.waypoint.delete"));
	}

	@Override
	public void tick() {
		super.tick();
		if (confirmUntil != 0 && System.currentTimeMillis() > confirmUntil) {
			confirmUntil = 0;
			updateButtons();
		}
	}

	// ---------------------------------------------------------------- layout

	private int cell() {
		return Math.max(64, Math.min(120, (width - 24) / 4));
	}

	private int columns() {
		return Math.max(1, (width - 16) / (cell() + 6));
	}

	private int gridLeft() {
		int cols = columns();
		return (width - cols * (cell() + 6) + 6) / 2;
	}

	private int top() {
		return HEADER + 6;
	}

	private int bottom() {
		return height - 46;
	}

	private int rowH() {
		return cell() * 9 / 16 + 6;
	}

	private int contentH() {
		List<Shot> s = shots;
		int n = s == null ? 0 : s.size();
		return (n + columns() - 1) / columns() * rowH();
	}

	@Override
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		CryoTheme.frameDelta(lastNanos);
		ThumbnailCache.pump(minecraft, 3);
		List<Shot> list = shots;
		int top = top(), bottom = bottom();
		if (list == null || list.isEmpty()) {
			panel(c, 12, top, width - 24, 30);
			c.drawCenteredString(font, Component.translatable(list == null ? "nitrogenium.shots.loading" : "nitrogenium.shots.empty"),
					width / 2, top + 11, CryoTheme.TEXT_DIM);
			return;
		}
		int cell = cell(), ch = cell * 9 / 16, cols = columns(), left = gridLeft(), rh = rowH();
		c.enableScissor(0, top, width, bottom);
		for (int i = 0; i < list.size(); i++) {
			int x = left + (i % cols) * (cell + 6);
			int y = top + (i / cols) * rh - (int) scroll;
			if (y + ch < top || y > bottom) continue;
			Shot s = list.get(i);
			boolean sel = s.equals(selected);
			boolean hover = mouseX >= x && mouseX < x + cell && mouseY >= y && mouseY < y + ch && mouseY >= top && mouseY < bottom;
			CryoTheme.rounded(c, x, y, cell, ch, 0xFF0A0F16);
			ThumbnailCache.Thumb t = ThumbnailCache.get(s.path(), s.modified());
			if (t != null) {
				// fit inside the cell, keeping the aspect ratio
				float k = Math.min((cell - 2) / (float) t.width(), (ch - 2) / (float) t.height());
				int dw = Math.max(1, Math.round(t.width() * k)), dh = Math.max(1, Math.round(t.height() * k));
				c.blit(RenderPipelines.GUI_TEXTURED, t.id(), x + (cell - dw) / 2, y + (ch - dh) / 2, 0f, 0f, dw, dh,
						t.width(), t.height(), t.width(), t.height());
			} else if (ThumbnailCache.failed(s.path(), s.modified())) {
				c.drawCenteredString(font, "?", x + cell / 2, y + ch / 2 - 4, CryoTheme.TEXT_MUTED);
			} else {
				c.drawCenteredString(font, "…", x + cell / 2, y + ch / 2 - 4, CryoTheme.TEXT_MUTED);
			}
			CryoTheme.outline(c, x, y, cell, ch, sel ? CryoTheme.BORDER_HI : hover ? CryoTheme.alpha(CryoTheme.BORDER_HI, 0x90) : CryoTheme.BORDER);
		}
		c.disableScissor();
		if (selected != null) {
			String info = selected.path().getFileName() + "  ·  " + DATE.format(Instant.ofEpochMilli(selected.modified()))
					+ "  ·  " + String.format(Locale.ROOT, "%.1f MB", selected.size() / 1048576.0);
			c.drawCenteredString(font, CryoTheme.fit(font, info, width - 16), width / 2, height - 40, CryoTheme.TEXT_DIM);
		}
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		return mouseClicked(new MouseButtonEvent(mouseX, mouseY, button), false);
	}

	private boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click.x(), click.y(), click.button())) return true;
		List<Shot> list = shots;
		if (list == null || click.y() < top() || click.y() >= bottom()) return false;
		int cell = cell(), ch = cell * 9 / 16, cols = columns(), rh = rowH();
		int col = (int) Math.floor((click.x() - gridLeft()) / (cell + 6));
		int row = (int) Math.floor((click.y() - top() + scroll) / rh);
		double inY = (click.y() - top() + scroll) - row * rh;
		double inX = (click.x() - gridLeft()) - col * (cell + 6);
		int i = row * cols + col;
		if (col >= 0 && col < cols && inX < cell && inY < ch && i >= 0 && i < list.size()) {
			Shot s = list.get(i);
			if (!s.equals(selected)) confirmUntil = 0;
			selected = s;
			updateButtons();
			return true;
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		scrollBy(-verticalAmount * rowH());
		return true;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double offsetX, double offsetY) {
		return mouseDragged(new MouseButtonEvent(mouseX, mouseY, button), offsetX, offsetY);
	}

	private boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (super.mouseDragged(click.x(), click.y(), click.button(), offsetX, offsetY)) return true;
		scrollBy(-offsetY);
		return true;
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		return keyPressed(new KeyEvent(keyCode, scanCode, modifiers));
	}

	private boolean keyPressed(KeyEvent input) {
		if (input.input() == GLFW.GLFW_KEY_DELETE) {
			deleteSelected();
			return true;
		}
		return super.keyPressed(input.key(), input.scancode(), input.modifiers());
	}

	private void scrollBy(double d) {
		int max = Math.max(0, contentH() - (bottom() - top()));
		scroll = Math.max(0, Math.min(max, scroll + d));
	}

	@Override
	public void removed() {
		super.removed();
		// thumbnails stay cached (LRU) for the next opening; the GPU memory is bounded by ThumbnailCache.MAX
	}
}
