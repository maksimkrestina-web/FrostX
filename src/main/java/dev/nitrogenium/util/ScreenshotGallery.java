package dev.nitrogenium.util;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Android: screenshots land deep in the launcher's private game folder, where the gallery never
 * looks. After the screenshot key is pressed, new files are copied to Pictures/Minecraft, which
 * Android indexes, so they appear in the gallery and can be shared.
 * <p>
 * The game thread only notes the key press; listing the folder and copying run on
 * {@link IoExecutor}, and the result message is shown back on the game thread.
 */
public final class ScreenshotGallery {
	public static final Path TARGET = Path.of("/storage/emulated/0/Pictures/Minecraft");
	private static boolean wasPressed;
	private static long watchFrom, watchUntil;
	private static int ticks;
	private static volatile boolean warned;
	private static volatile boolean scanning;

	private ScreenshotGallery() {
	}

	public static void onTick(MinecraftClient client) {
		if (!NitrogeniumConfig.get().screenshotsToGallery || !EnvironmentDetector.get().android()) return;
		boolean pressed = client.options.screenshotKey.isPressed();
		long now = System.currentTimeMillis();
		if (pressed && !wasPressed) {
			watchFrom = now - 1000;
			watchUntil = now + 6000;
		}
		wasPressed = pressed;
		if (now > watchUntil || ++ticks % 10 != 0 || scanning) return;
		scanning = true;
		File dir = new File(client.runDirectory, "screenshots");
		long from = watchFrom;
		IoExecutor.submit(() -> {
			try {
				copyNew(client, dir, from);
			} finally {
				scanning = false;
			}
		});
	}

	private static void copyNew(MinecraftClient client, File dir, long from) {
		File[] files = dir.listFiles((d, n) -> n.endsWith(".png"));
		if (files == null) return;
		for (File f : files) {
			if (f.lastModified() < from) continue;
			Path dest = TARGET.resolve(f.getName());
			if (Files.exists(dest)) continue;
			boolean ok = copy(f.toPath());
			client.execute(() -> {
				if (client.inGameHud == null) return;
				if (ok) client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.screenshot.gallery"), false);
				else if (!warned) {
					warned = true;
					client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.screenshot.no_access"), false);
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
