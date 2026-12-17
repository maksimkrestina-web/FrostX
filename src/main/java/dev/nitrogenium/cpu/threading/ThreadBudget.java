package dev.nitrogenium.cpu.threading;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentInfo;

/**
 * Thermal-aware worker thread sizing for ARM big.LITTLE phones.
 * <p>
 * Reserved cores cover the render/GL thread, the integrated server tick thread and Android
 * itself (audio, input, the GL translator's own thread). On phones we additionally never use more
 * workers than there are performance cores, because work landing on saturated little cores is
 * slow and keeps the whole cluster hot.
 */
public final class ThreadBudget {
	private ThreadBudget() {
	}

	public static int workerThreads(NitrogeniumConfig cfg, EnvironmentInfo env) {
		if (cfg.chunkUpdateThreads > 0) {
			return Math.min(cfg.chunkUpdateThreads, Math.max(1, env.cpuCores() - 1));
		}
		int available = env.cpuCores() - cfg.reservedCores;
		if (env.android()) {
			// never spread workers over every little core, but keep at least half the cores busy-able
			available = Math.min(available, Math.max(env.bigCores(), env.cpuCores() / 2));
			return Math.max(2, Math.min(6, available));
		}
		return Math.max(1, available);
	}
}
