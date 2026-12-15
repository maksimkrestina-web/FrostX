package dev.frostx.cpu.threading;

import dev.frostx.config.FrostXConfig;
import dev.frostx.core.detect.EnvironmentInfo;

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

	public static int workerThreads(FrostXConfig cfg, EnvironmentInfo env) {
		if (cfg.chunkUpdateThreads > 0) {
			return Math.min(cfg.chunkUpdateThreads, Math.max(1, env.cpuCores() - 1));
		}
		int available = env.cpuCores() - cfg.reservedCores;
		if (env.android()) {
			available = Math.min(available, Math.max(1, env.bigCores()));
		}
		return Math.max(1, available);
	}
}
