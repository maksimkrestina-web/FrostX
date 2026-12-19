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
 * looks. After the screenshot key is pressed, the new file is copied to Pictures/Minecraft, which
 * Android indexes, so it appears in the gallery and can be shared.
 */
public final class ScreenshotGallery {
	private static final Path TARGET = Path.of("/storage/emulated/0/Pictures/Minecraft");
	private static boolean wasPressed;
	private static long watchFrom, watchUntil;
	private static int ticks;
	private static boolean warned;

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
		if (now > watchUntil || ++ticks % 10 != 0) return;
		File[] files = new File(client.runDirectory, "screenshots").listFiles((d, n) -> n.endsWith(".png"));
		if (files == null) return;
		for (File f : files) {
			if (f.lastModified() < watchFrom) continue;
			Path dest = TARGET.resolve(f.getName());
			if (Files.exists(dest)) continue;
			try {
				Files.createDirectories(TARGET);
				Files.copy(f.toPath(), dest, StandardCopyOption.COPY_ATTRIBUTES);
				if (client.inGameHud != null) client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.screenshot.gallery"), false);
			} catch (Exception e) {
				watchUntil = 0;
				if (!warned) {
					warned = true;
					Nitrogenium.LOGGER.warn("[Nitrogenium] Could not copy the screenshot to {}: {}", TARGET, e.toString());
					if (client.inGameHud != null) client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.screenshot.no_access"), false);
				}
			}
		}
	}
}
