package dev.nitrogenium.util.shots;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.IoExecutor;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * After a screenshot: a small picture of it in the corner, and on a phone a copy where its gallery looks (the game keeps them deep in
 * the folder of the launcher). The game says itself that it takes one; what comes then happens on a thread for files.
 */
public final class Shots {
	private static final Path GALLERY = Path.of("/storage/emulated/0/Pictures/Minecraft");
	private static final long SHOWN = 3800;
	private static volatile int taken;
	private static volatile boolean busy, refused;
	private static long since, until;
	private static int ticks;

	/** The last one, once it is on the disk. */
	private static volatile File fresh;
	private static volatile boolean copied;
	/** What is in the corner; the last one that was, so that it does not come again. */
	private static File shown, done;
	private static long shownAt;
	private static float there;
	private static long clock;

	private Shots() {
	}

	/** The game takes one now, whatever key or screen asked for it. */
	public static void onGrab() {
		taken++;
		long now = System.currentTimeMillis();
		since = now - 1000;
		until = now + 8000;
	}

	/** So many since the start. */
	public static int taken() {
		return taken;
	}

	private static boolean phone() {
		return EnvironmentDetector.get().android();
	}

	public static void onTick(Minecraft client) {
		if (System.currentTimeMillis() > until || busy || ++ticks % 5 != 0) return;
		busy = true;
		File folder = new File(client.gameDirectory, "screenshots");
		long after = since;
		IoExecutor.submit(() -> {
			try {
				File[] all = folder.listFiles((d, n) -> n.endsWith(".png"));
				File last = null;
				if (all != null) for (File f : all) if (f.lastModified() >= after && f.length() > 0 && !f.equals(fresh) && (last == null || f.lastModified() > last.lastModified())) last = f;
				if (last == null) return;
				copied = phone() && NitrogeniumConfig.get().screenshotsToGallery && copy(last.toPath());
				fresh = last;
			} finally {
				busy = false;
			}
		});
	}

	/** Into the gallery of the phone; false if the system does not allow it. */
	public static boolean copy(Path file) {
		try {
			Files.createDirectories(GALLERY);
			Files.copy(file, GALLERY.resolve(file.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
			return true;
		} catch (IOException | RuntimeException e) {
			if (!refused) Nitrogenium.LOGGER.warn("[Nitrogenium] A screenshot cannot be copied to {}: {}", GALLERY, e.toString());
			refused = true;
			return false;
		}
	}

	/** The picture in the corner. Over the world only. */
	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		File f = fresh;
		long now = System.currentTimeMillis(), nano = System.nanoTime();
		float dt = Math.min(0.1f, (nano - clock) / 1e9f);
		clock = nano;
		if (f != null && !f.equals(done)) {
			done = f;
			shown = NitrogeniumConfig.get().shotPreview ? f : null;
			shownAt = now;
			there = 0f;
		}
		if (shown == null) return;
		Thumbs.pump(client, 1);
		Thumbs.Thumb t = Thumbs.get(shown.toPath(), shown.lastModified(), Thumbs.SMALL);
		if (t == null) {
			if (now - shownAt > 4000) shown = null;
			return;
		}
		if (there == 0f) shownAt = now;
		boolean leaves = now - shownAt > SHOWN;
		there = CryoTheme.approach(there, leaves ? 0f : 1f, leaves ? 11f : 13f, dt);
		if (leaves && there < 0.03f) {
			shown = null;
			return;
		}
		int w = 112, h = Math.round(w * t.height() / (float) t.width()), high = h + 17, x = c.guiWidth() - w - 6, y = c.guiHeight() - high - HudLayout.up(null, 8, high + 3);
		Ui.push(c);
		Ui.move(c, x + (1f - CryoTheme.easeOutCubic(there)) * (w + 12), y);
		CryoTheme.glass(c, -2, -2, w + 4, high + 3, HudLayout.bg(0xD0000000 | Theme.base()), 0x90000000 | Theme.accent());
		Ui.picture(c, t.id(), 0, 0, w, h, t.width(), t.height());
		// the light of the flash
		float flash = Math.max(0f, 1f - (now - shownAt) / 350f);
		if (flash > 0.02f) c.fill(0, 0, w, h, Math.round(200 * flash) << 24 | 0xffffff);
		Glyph.CAMERA.draw(c, 3, h + 4, CryoTheme.ICE);
		Component text = Component.translatable(copied ? "nitrogenium.shots.in_gallery" : "nitrogenium.shots.saved");
		Ui.text(c, client.font, CryoTheme.fit(client.font, text.getString(), w - 18), 16, h + 5, 0xFFE6F2FF, true);
		Ui.pop(c);
	}
}
