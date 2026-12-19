package dev.nitrogenium.governor;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Early warnings before the device gets in the way: memory almost full (a crash or long freezes
 * follow), the phone overheating (the system will throttle it), the battery running low. Checked
 * every 5 seconds, each warning at most once every 5 minutes, shown above the hotbar.
 */
public final class HealthWarnings {
	private static final long REPEAT_MS = 5 * 60_000L;
	private static final Path[] BATTERY = {Path.of("/sys/class/power_supply/battery/capacity"), Path.of("/sys/class/power_supply/BAT0/capacity"),
			Path.of("/sys/class/power_supply/BAT1/capacity")};
	private static int ticks;
	private static long lastMemory, lastHeat, lastBattery;
	private static int memoryStrikes;
	private static boolean batteryReadable = true;

	private HealthWarnings() {
	}

	public static void onTick(MinecraftClient client) {
		if (!NitrogeniumConfig.get().healthWarnings || client.player == null || client.inGameHud == null) return;
		if (++ticks % 100 != 0) return;
		long now = System.currentTimeMillis();
		Runtime rt = Runtime.getRuntime();
		double used = (rt.totalMemory() - rt.freeMemory()) / (double) rt.maxMemory();
		// right after a collection usage is low; staying high for 3 checks (15 s) means a real shortage
		memoryStrikes = used > 0.9 ? memoryStrikes + 1 : 0;
		if (memoryStrikes >= 3 && now - lastMemory > REPEAT_MS) {
			lastMemory = now;
			show(client, Text.translatable("nitrogenium.warn.memory", Math.round(used * 100)));
			return;
		}
		if (ThermalProbe.isHot() && now - lastHeat > REPEAT_MS) {
			lastHeat = now;
			show(client, Text.translatable("nitrogenium.warn.heat"));
			return;
		}
		int battery = battery();
		if (battery >= 0 && battery <= 15 && now - lastBattery > REPEAT_MS) {
			lastBattery = now;
			show(client, Text.translatable("nitrogenium.warn.battery", battery));
		}
	}

	private static void show(MinecraftClient client, Text text) {
		client.inGameHud.setOverlayMessage(text.copy().formatted(Formatting.GOLD), false);
	}

	/** Battery level in percent, or -1 where the system does not expose it. */
	private static int battery() {
		if (!batteryReadable) return -1;
		for (Path p : BATTERY) {
			try {
				if (Files.isReadable(p)) return Integer.parseInt(Files.readString(p).trim());
			} catch (Exception ignored) {
			}
		}
		batteryReadable = false;
		return -1;
	}
}
