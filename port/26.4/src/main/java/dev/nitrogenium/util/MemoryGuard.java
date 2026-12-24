package dev.nitrogenium.util;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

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

	public static void onTick(Minecraft client) {
		// not while a menu is open: the video settings slider would jump back under the finger
		if (client.options == null || client.gui.screen() != null || !active()) return;
		long heap = EnvironmentDetector.get().heapMaxMb();
		int cap = safeViewDistance(heap);
		var view = client.options.renderDistance();
		boolean changed = false;
		if (view.get() > cap) {
			view.set(cap);
			changed = true;
		}
		var sim = client.options.simulationDistance();
		int simCap = safeSimulationDistance(heap);
		if (sim.get() > simCap) {
			sim.set(simCap);
			changed = true;
		}
		if (changed) {
			client.options.save();
			Nitrogenium.LOGGER.info("[Nitrogenium] Memory guard: render distance capped at {} chunks, simulation at {} (heap {} MB)",
					cap, simCap, heap);
			if (client.gui != null) {
				client.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.memory_guard.capped", cap, heap), false);
			}
		}
	}
}
