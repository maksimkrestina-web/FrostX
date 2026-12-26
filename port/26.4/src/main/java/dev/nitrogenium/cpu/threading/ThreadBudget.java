package dev.nitrogenium.cpu.threading;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentInfo;

/**
 * Worker thread sizing (Minecraft's main worker pool: chunk meshing, world generation, IO helpers).
 * <p>
 * Some cores are always left to the threads that set the frame rate: the render/GL thread, the
 * integrated server's tick thread and the sound engine / OS (on phones also input and the GL
 * translator's own thread).
 * <ul>
 *   <li><b>Phones and tablets</b>: {@code cores - reservedCores}, but never more workers than
 *       performance cores (or half the cores), because work landing on saturated little cores is
 *       slow and keeps the whole cluster hot. 1..6 workers; 2 minimum only from 6 cores up, since
 *       on a 4-core SoC a second worker would compete with the render and server threads.</li>
 *   <li><b>PCs</b>: {@code availableProcessors} counts SMT threads, so the reserve scales with the
 *       machine (a quarter of the logical cores, at most {@code reservedCores}): 4 threads keep 3
 *       workers like vanilla, 16 threads keep 3 free. At most 16 workers: chunk meshing stops
 *       scaling well before that and every worker holds its own buffers.</li>
 *   <li>An explicit Chunk Threads value wins but always leaves one core free.</li>
 * </ul>
 */
public final class ThreadBudget {
	static final int ANDROID_MAX = 6;
	static final int DESKTOP_MAX = 16;

	private ThreadBudget() {
	}

	/** For measurements: this many instead of what suits the device, 0 for none. */
	private static int forced;

	public static int workerThreads(NitrogeniumConfig cfg, EnvironmentInfo env) {
		if (forced > 0) return forced;
		return compute(env.cpuCores(), env.bigCores(), env.android(), cfg.reservedCores, cfg.chunkUpdateThreads);
	}

	/**
	 * @param cores    logical processors the JVM may use ({@code availableProcessors}, container
	 *                 and affinity limits included)
	 * @param bigCores performance cores on big.LITTLE phones (0 or {@code cores} when unknown)
	 * @param reserved cores kept free (setting, 1..4)
	 * @param override user's Chunk Threads value, 0 = automatic
	 */
	static int compute(int cores, int bigCores, boolean android, int reserved, int override) {
		cores = Math.max(1, cores);
		if (override > 0) return Math.max(1, Math.min(override, cores - 1));
		reserved = Math.max(1, reserved);
		if (android) {
			int available = cores - reserved;
			int performance = bigCores > 0 && bigCores <= cores ? bigCores : cores;
			available = Math.min(available, Math.max(performance, cores / 2));
			int floor = cores >= 6 ? 2 : 1;
			return Math.max(floor, Math.min(ANDROID_MAX, available));
		}
		int reserve = Math.min(reserved, Math.max(1, cores / 4));
		return Math.max(1, Math.min(DESKTOP_MAX, cores - reserve));
	}
}
