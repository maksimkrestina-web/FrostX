package dev.nitrogenium.governor;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.List;

/**
 * Tracks time spent in garbage collection. Some Android JREs ship without java.management,
 * in which case the monitor silently reports zero.
 */
public final class GcMonitor {
	private static boolean loggedOnce;
	private final List<GarbageCollectorMXBean> beans;
	private long lastTotalMs;

	public GcMonitor() {
		List<GarbageCollectorMXBean> found;
		try {
			found = ManagementFactory.getGarbageCollectorMXBeans();
		} catch (Throwable t) {
			found = List.of();
		}
		this.beans = found;
		this.lastTotalMs = totalMs();
		if (!loggedOnce) {
			loggedOnce = true;
			StringBuilder names = new StringBuilder();
			for (GarbageCollectorMXBean b : found) names.append(b.getName()).append("; ");
			dev.nitrogenium.Nitrogenium.LOGGER.info("[Nitrogenium] Garbage collectors: {} max heap {} MB", names.length() == 0 ? "unknown" : names,
					Runtime.getRuntime().maxMemory() / (1024 * 1024));
		}
	}

	public boolean available() {
		return !beans.isEmpty();
	}

	/** Milliseconds spent in GC since the previous call. */
	public long deltaMs() {
		long now = totalMs();
		long delta = Math.max(0L, now - lastTotalMs);
		lastTotalMs = now;
		return delta;
	}

	private long totalMs() {
		long total = 0L;
		for (int i = 0, n = beans.size(); i < n; i++) {
			long t = beans.get(i).getCollectionTime();
			if (t > 0) total += t;
		}
		return total;
	}
}
