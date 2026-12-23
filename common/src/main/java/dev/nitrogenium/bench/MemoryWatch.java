package dev.nitrogenium.bench;

import com.sun.management.GarbageCollectionNotificationInfo;
import dev.nitrogenium.governor.AllocationMonitor;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.management.Notification;
import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;

/**
 * Java's memory during one run: every stop with its reason, and which threads filled the memory.
 * Everything here is optional: a Java without these interfaces gives empty answers.
 */
final class MemoryWatch implements NotificationListener {
	private record Stop(String reason, long ms) {
	}

	private final List<NotificationEmitter> sources = new ArrayList<>();
	private final List<Stop> stops = new ArrayList<>();
	private Map<Long, Long> before = Map.of();
	private long startNanos;

	MemoryWatch() {
		try {
			for (var bean : ManagementFactory.getGarbageCollectorMXBeans()) {
				if (bean instanceof NotificationEmitter e) {
					e.addNotificationListener(this, null, null);
					sources.add(e);
				}
			}
		} catch (Throwable ignored) {
			// not available on this Java
		}
	}

	void close() {
		for (NotificationEmitter e : sources) {
			try {
				e.removeNotificationListener(this);
			} catch (Throwable ignored) {
				// was not registered
			}
		}
		sources.clear();
	}

	@Override
	public void handleNotification(Notification n, Object handback) {
		try {
			if (!GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(n.getType())) return;
			var info = GarbageCollectionNotificationInfo.from((CompositeData) n.getUserData());
			if (info.getGcName().endsWith("Cycles")) return; // ZGC, Shenandoah: work beside the game
			synchronized (stops) {
				stops.add(new Stop(info.getGcName() + ", " + info.getGcCause(), info.getGcInfo().getDuration()));
			}
		} catch (Throwable ignored) {
			// an event of an unknown shape
		}
	}

	/** Start of a run. */
	void begin() {
		synchronized (stops) {
			stops.clear();
		}
		before = allocated();
		startNanos = System.nanoTime();
	}

	private static com.sun.management.ThreadMXBean threads() {
		return ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean t && t.isThreadAllocatedMemorySupported()
				&& t.isThreadAllocatedMemoryEnabled() ? t : null;
	}

	private static Map<Long, Long> allocated() {
		Map<Long, Long> out = new HashMap<>();
		try {
			var bean = threads();
			if (bean == null) return out;
			long[] ids = bean.getAllThreadIds(), bytes = bean.getThreadAllocatedBytes(ids);
			for (int i = 0; i < ids.length; i++) if (bytes[i] >= 0) out.put(ids[i], bytes[i]);
		} catch (Throwable ignored) {
			// not available on this Java
		}
		return out;
	}

	/** End of a run: "stops 12, 340 ms, longest 61 [...]; new objects 210 MB/s (Render thread 60, ...)". */
	String end() {
		double seconds = Math.max(0.001, (System.nanoTime() - startNanos) / 1e9);
		StringBuilder s = new StringBuilder();
		Map<String, long[]> byReason = new TreeMap<>();
		long sum = 0, longest = 0;
		synchronized (stops) {
			for (Stop p : stops) {
				long[] v = byReason.computeIfAbsent(p.reason(), k -> new long[2]);
				v[0]++;
				v[1] += p.ms();
				sum += p.ms();
				longest = Math.max(longest, p.ms());
			}
			s.append("stops ").append(stops.size()).append(", ").append(sum).append(" ms, longest ").append(longest);
		}
		String sep = " [";
		for (var e : byReason.entrySet()) {
			s.append(sep).append(e.getKey()).append(": ").append(e.getValue()[0]).append("x ").append(e.getValue()[1]).append(" ms");
			sep = "; ";
		}
		if (!byReason.isEmpty()) s.append(']');
		try {
			Map<String, Long> groups = new HashMap<>();
			long total = 0;
			var bean = threads();
			for (var e : allocated().entrySet()) {
				long made = e.getValue() - before.getOrDefault(e.getKey(), 0L);
				if (made <= 0) continue;
				total += made;
				var info = bean.getThreadInfo(e.getKey(), 0);
				groups.merge(info == null ? "?" : AllocationMonitor.group(info.getThreadName()), made, Long::sum);
			}
			if (total > 0) {
				s.append("; new objects ").append(rate(total, seconds)).append(" MB/s (");
				List<Map.Entry<String, Long>> order = new ArrayList<>(groups.entrySet());
				order.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
				for (int i = 0; i < order.size() && i < 4; i++) s.append(i > 0 ? ", " : "").append(order.get(i).getKey()).append(' ').append(rate(order.get(i).getValue(), seconds));
				s.append(')');
			}
		} catch (Throwable ignored) {
			// not available on this Java
		}
		Runtime rt = Runtime.getRuntime();
		return s.append("; heap ").append(rt.totalMemory() - rt.freeMemory() >> 20).append(" of ").append(rt.maxMemory() >> 20).append(" MB").toString();
	}

	private static String rate(long bytes, double seconds) {
		return String.format(Locale.ROOT, "%.0f", bytes / 1048576.0 / seconds);
	}
}
