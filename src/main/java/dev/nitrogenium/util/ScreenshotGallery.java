package dev.nitrogenium.util;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Android: screenshots land deep in the launcher's private game folder, where the gallery never
 * looks. After a screenshot is taken, new files are copied to Pictures/Minecraft, which
 * Android indexes, so they appear in the gallery and can be shared.
 * <p>
 * The game reports the screenshot itself ({@link #onGrab}): it handles the key before the key binding
 * ever counts as pressed, so watching the binding missed every short press. The game thread only
 * notes the time; listing the folder and copying run on
 * {@link IoExecutor}, and the result message is shown back on the game thread.
 */
public final class ScreenshotGallery {
	public static final Path TARGET = Path.of("/storage/emulated/0/Pictures/Minecraft");
	private static volatile int grabs;
	private static long watchFrom, watchUntil;
	private static int ticks;
	private static volatile boolean warned;
	private static volatile boolean scanning;

	private ScreenshotGallery() {
	}

	/** The game saves a screenshot now (any key, any screen). */
	public static void onGrab() {
		grabs++;
		long now = System.currentTimeMillis();
		watchFrom = now - 1000;
		watchUntil = now + 8000;
	}

	/** Screenshots seen since the start. */
	public static int grabs() {
		return grabs;
	}

	public static void onTick(Minecraft client) {
		if (!NitrogeniumConfig.get().screenshotsToGallery || !EnvironmentDetector.get().android()) return;
		long now = System.currentTimeMillis();
		if (now > watchUntil || ++ticks % 10 != 0 || scanning) return;
		scanning = true;
		File dir = new File(client.gameDirectory, "screenshots");
		long from = watchFrom;
		IoExecutor.submit(() -> {
			try {
				copyNew(client, dir, from);
			} finally {
				scanning = false;
			}
		});
	}

	private static void copyNew(Minecraft client, File dir, long from) {
		File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
		if (files == null) return;
		for (File f : files) {
			if (f.lastModified() < from) continue;
			Path dest = TARGET.resolve(f.getName());
			if (Files.exists(dest)) continue;
			boolean ok = copy(f.toPath());
			client.execute(() -> {
				if (client.gui == null) return;
				if (ok) client.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.screenshot.gallery"), false);
				else if (!warned) {
					warned = true;
					client.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.screenshot.no_access"), false);
				}
			});
			if (!ok) {
				watchUntil = 0;
				return;
			}
		}
	}

	/** Copies one screenshot into the phone's gallery folder; false when that is not possible. */
	public static boolean copy(Path file) {
		try {
			Files.createDirectories(TARGET);
			Files.copy(file, TARGET.resolve(file.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES, StandardCopyOption.REPLACE_EXISTING);
			return true;
		} catch (Exception e) {
			if (!warned) Nitrogenium.LOGGER.warn("[Nitrogenium] Could not copy the screenshot to {}: {}", TARGET, e.toString());
			return false;
		}
	}
}
