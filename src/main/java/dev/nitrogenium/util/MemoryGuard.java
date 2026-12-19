package dev.nitrogenium.util;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

/**
 * Keeps the render distance within what the Java heap can hold on Android. With the integrated
 * server, 32 chunks generate and keep about 4000 chunk columns twice (server and client) plus their
 * meshes; on a 2 GB heap the collector then runs back to back and the launcher process is killed
 * without a crash report. The cap follows the heap the launcher gave the game.
 */
public final class MemoryGuard {
	private MemoryGuard() {
	}

	/** Largest render distance that stays safe for this heap. */
	public static int safeViewDistance(long heapMb) {
		if (heapMb < 1600) return 10;
		if (heapMb < 2600) return 16;
		if (heapMb < 3600) return 20;
		return 24;
	}

	/** Simulation distance cap: the integrated server's ticking area grows with its square. */
	public static int safeSimulationDistance(long heapMb) {
		return heapMb < 2600 ? 8 : 12;
	}

	public static boolean active() {
		EnvironmentInfo env = EnvironmentDetector.get();
		return env != null && env.android() && NitrogeniumConfig.get().memoryGuard;
	}

	public static void onTick(MinecraftClient client) {
		// not while a menu is open: the video settings slider would jump back under the finger
		if (client.options == null || client.currentScreen != null || !active()) return;
		long heap = EnvironmentDetector.get().heapMaxMb();
		int cap = safeViewDistance(heap);
		var view = client.options.getViewDistance();
		boolean changed = false;
		if (view.getValue() > cap) {
			view.setValue(cap);
			changed = true;
		}
		var sim = client.options.getSimulationDistance();
		int simCap = safeSimulationDistance(heap);
		if (sim.getValue() > simCap) {
			sim.setValue(simCap);
			changed = true;
		}
		if (changed) {
			client.options.write();
			Nitrogenium.LOGGER.info("[Nitrogenium] Memory guard: render distance capped at {} chunks, simulation at {} (heap {} MB)",
					cap, simCap, heap);
			if (client.inGameHud != null) {
				client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.memory_guard.capped", cap, heap), false);
			}
		}
	}
}
