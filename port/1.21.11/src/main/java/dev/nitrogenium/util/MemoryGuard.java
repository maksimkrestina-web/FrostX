package dev.nitrogenium.util;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/**
 * On a phone the launcher gives the game a fixed piece of memory, and a world with many chunks fills it until the system ends the
 * game without a word. This keeps the distances within what that piece can hold.
 */
public final class MemoryGuard {
	private MemoryGuard() {
	}

	public static int safeViewDistance(long megabytes) {
		return megabytes < 1600 ? 10 : megabytes < 2600 ? 16 : megabytes < 3600 ? 20 : 24;
	}

	/** What the server in the game keeps moving grows with the square of it. */
	public static int safeSimulationDistance(long megabytes) {
		return megabytes < 2600 ? 8 : 12;
	}

	public static boolean active() {
		EnvironmentInfo env = EnvironmentDetector.get();
		return env != null && env.android() && NitrogeniumConfig.get().memoryGuard;
	}

	private static boolean lower(OptionInstance<Integer> o, int most) {
		if (o.get() <= most) return false;
		o.set(most);
		return true;
	}

	public static void onTick(Minecraft client) {
		// not in a menu: the slider would jump back under the finger
		if (client.options == null || !Ui.noScreen(client) || !active()) return;
		long memory = EnvironmentDetector.get().heapMaxMb();
		int view = safeViewDistance(memory), simulation = safeSimulationDistance(memory);
		if (!(lower(client.options.renderDistance(), view) | lower(client.options.simulationDistance(), simulation))) return;
		client.options.save();
		Nitrogenium.LOGGER.info("[Nitrogenium] {} MB of memory: render distance at most {}, simulation {}", memory, view, simulation);
		Ui.overlay(client, Component.translatable("nitrogenium.memory_guard.capped", view, memory));
	}
}
