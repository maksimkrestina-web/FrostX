package dev.nitrogenium.governor;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * Tracks time the game is stopped by garbage collection. Some Android JREs ship without
 * java.management, in which case the monitor silently reports zero.
 * <p>
 * Only collectors whose time is pause time count. G1's "G1 Concurrent GC" bean and ZGC's /
 * Shenandoah's "Cycles" beans report work done next to the running game (on other cores); counting
 * it made the governor treat a healthy concurrent collector as a GC problem. ZGC and Shenandoah
 * report their real stops in separate "Pauses" beans, which are kept.
 */
public final class GcMonitor {
	private static boolean loggedOnce;
	private final GarbageCollectorMXBean[] beans;
	private long lastTotalMs;
	private long lastCount;

	public GcMonitor() {
		this(GcMonitor::countsAsPause);
	}

	GcMonitor(java.util.function.Predicate<String> counts) {
		List<GarbageCollectorMXBean> all;
		try {
			all = ManagementFactory.getGarbageCollectorMXBeans();
		} catch (Throwable t) {
			all = List.of();
		}
		List<GarbageCollectorMXBean> pauses = new ArrayList<>();
		for (GarbageCollectorMXBean b : all) {
			if (counts.test(b.getName())) pauses.add(b);
		}
		this.beans = pauses.toArray(new GarbageCollectorMXBean[0]);
		this.lastTotalMs = totalMs();
		this.lastCount = totalCount();
		if (!loggedOnce) {
			loggedOnce = true;
			StringBuilder names = new StringBuilder();
			for (GarbageCollectorMXBean b : all) {
				names.append(b.getName()).append(countsAsPause(b.getName()) ? "" : " (concurrent, not counted)").append("; ");
			}
			dev.nitrogenium.Nitrogenium.LOGGER.info("[Nitrogenium] Garbage collectors: {} max heap {} MB", names.length() == 0 ? "unknown" : names,
					Runtime.getRuntime().maxMemory() / (1024 * 1024));
		}
	}

	/** Whether a collector bean's time is time the application is stopped. */
	static boolean countsAsPause(String name) {
		if (name == null) return false;
		// "G1 Concurrent GC", "ZGC Cycles", "ZGC Major Cycles", "ZGC Minor Cycles", "Shenandoah Cycles"
		return !(name.contains("Concurrent") || name.endsWith("Cycles"));
	}

	/**
	 * Whether a collector bean's time is time the game stands still, taken exactly. Despite its name
	 * "G1 Concurrent GC" (JDK 20+) holds only the two stops of a concurrent cycle, Remark and Cleanup:
	 * its time matched the pauses in the collector's own log on JDK 21 and 25.
	 */
	static boolean stopsGame(String name) {
		return "G1 Concurrent GC".equals(name) || countsAsPause(name);
	}

	public boolean available() {
		return beans.length > 0;
	}

	/** Milliseconds spent in GC pauses since the previous call. */
	public long deltaMs() {
		long now = totalMs();
		long delta = Math.max(0L, now - lastTotalMs);
		lastTotalMs = now;
		return delta;
	}

	/** Collections (pausing ones) since the previous call. */
	public long deltaCount() {
		long now = totalCount();
		long delta = Math.max(0L, now - lastCount);
		lastCount = now;
		return delta;
	}

	private long totalMs() {
		long total = 0L;
		for (GarbageCollectorMXBean b : beans) {
			long t = b.getCollectionTime();
			if (t > 0) total += t;
		}
		return total;
	}

	private long totalCount() {
		long total = 0L;
		for (GarbageCollectorMXBean b : beans) {
			long c = b.getCollectionCount();
			if (c > 0) total += c;
		}
		return total;
	}
}
