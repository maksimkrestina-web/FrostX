package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds out WHO fills the heap: every 15 s it logs how many MB/s each thread group allocated
 * (render thread, integrated server, chunk workers, IO...). Garbage-collection pauses are caused by
 * allocation, so this tells which part of the game to optimise next. Runs on its own daemon thread.
 * <p>
 * Diagnostics only, so it is off unless the JVM is started with {@code -Dnitrogenium.allocMonitor=true}.
 * It reads thread ids, names and allocation counters without stack traces: no safepoint pause.
 */
public final class AllocationMonitor {
	private static final long INTERVAL_MS = 15_000L;
	private static volatile boolean started;

	private AllocationMonitor() {
	}

	public static synchronized void start() {
		if (started) return;
		started = true;
		logJvmArguments();
		if (!Boolean.getBoolean("nitrogenium.allocMonitor")) return;
		ThreadMXBean bean;
		try {
			bean = ManagementFactory.getThreadMXBean();
		} catch (Throwable t) {
			return;
		}
		if (!(bean instanceof com.sun.management.ThreadMXBean sun) || !sun.isThreadAllocatedMemorySupported()) {
			Nitrogenium.LOGGER.info("[Nitrogenium] Per-thread allocation counters not supported by this JVM");
			return;
		}
		try {
			sun.setThreadAllocatedMemoryEnabled(true);
		} catch (Throwable ignored) {
			// already enabled or not switchable
		}
		Thread t = new Thread(() -> loop(sun), "Nitrogenium-AllocMonitor");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	private static void logJvmArguments() {
		try {
			RuntimeMXBean rt = ManagementFactory.getRuntimeMXBean();
			StringBuilder sb = new StringBuilder();
			for (String arg : rt.getInputArguments()) {
				if (arg.startsWith("-XX") || arg.startsWith("-Xm") || arg.startsWith("-Xs")) sb.append(arg).append(' ');
			}
			Nitrogenium.LOGGER.info("[Nitrogenium] JVM memory/GC arguments: {}", sb.length() == 0 ? "(defaults)" : sb.toString().trim());
		} catch (Throwable ignored) {
			// not available
		}
	}

	/** Diagnostics for CI (-Dnitrogenium.threadDump=true): stacks of server, worker and render threads. */
	private static void dumpThreads(com.sun.management.ThreadMXBean bean) {
		StringBuilder sb = new StringBuilder("[Nitrogenium] Thread dump");
		long[] dead = bean.findDeadlockedThreads();
		if (dead != null) sb.append(" DEADLOCK between ").append(dead.length).append(" threads");
		for (java.lang.management.ThreadInfo info : bean.dumpAllThreads(true, true)) {
			String n = info.getThreadName();
			if (!(n.startsWith("Server thread") || n.startsWith("Worker-") || n.startsWith("Render thread")
					|| n.startsWith("Nitrogenium") || n.startsWith("IO-Worker"))) continue;
			sb.append("\n  \"").append(n).append("\" ").append(info.getThreadState());
			if (info.getLockName() != null) sb.append(" on ").append(info.getLockName());
			if (info.getLockOwnerName() != null) sb.append(" owned by \"").append(info.getLockOwnerName()).append('"');
			StackTraceElement[] st = info.getStackTrace();
			for (int i = 0; i < Math.min(st.length, 18); i++) sb.append("\n      at ").append(st[i]);
		}
		Nitrogenium.LOGGER.info(sb.toString());
	}

	private static void loop(com.sun.management.ThreadMXBean bean) {
		// thread id -> allocated bytes / name at the previous sample; rebuilt every round, so threads
		// that ended are dropped instead of accumulating
		Map<Long, Long> previous = new HashMap<>();
		Map<Long, String> names = new HashMap<>();
		while (true) {
			try {
				Thread.sleep(INTERVAL_MS);
			} catch (InterruptedException e) {
				return;
			}
			if (Boolean.getBoolean("nitrogenium.threadDump")) dumpThreads(bean);
			try {
				long[] ids = bean.getAllThreadIds();
				long[] bytes = bean.getThreadAllocatedBytes(ids);
				// maxDepth 0: names and states only, no stack walk, so the JVM does not stop the world
				java.lang.management.ThreadInfo[] infos = bean.getThreadInfo(ids, 0);
				Map<Long, Long> current = new HashMap<>(ids.length * 2);
				Map<Long, String> currentNames = new HashMap<>(ids.length * 2);
				Map<String, Long> byGroup = new HashMap<>();
				long total = 0;
				for (int i = 0; i < ids.length; i++) {
					if (bytes[i] < 0 || infos[i] == null) continue;
					long id = ids[i];
					String name = names.get(id);
					if (name == null) name = infos[i].getThreadName();
					current.put(id, bytes[i]);
					currentNames.put(id, name);
					Long before = previous.get(id);
					if (before == null) continue;
					long delta = Math.max(0, bytes[i] - before);
					total += delta;
					byGroup.merge(group(name), delta, Long::sum);
				}
				previous = current;
				names = currentNames;
				if (total == 0) continue;
				List<Map.Entry<String, Long>> sorted = new ArrayList<>(byGroup.entrySet());
				sorted.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
				StringBuilder sb = new StringBuilder();
				int shown = 0;
				for (Map.Entry<String, Long> e : sorted) {
					if (shown++ == 5) break;
					sb.append(e.getKey()).append(' ').append(mbPerSec(e.getValue())).append(" MB/s; ");
				}
				Nitrogenium.LOGGER.info("[Nitrogenium] Allocation {} MB/s total: {}", mbPerSec(total), sb.toString().trim());
			} catch (Throwable t) {
				return;
			}
		}
	}

	private static String mbPerSec(long bytes) {
		double v = bytes / (1024.0 * 1024.0) / (INTERVAL_MS / 1000.0);
		return String.valueOf(Math.round(v * 10.0) / 10.0);
	}

	/** Collapses numbered thread names ("Worker-Main-3") into groups ("Worker-Main"). */
	private static String group(String name) {
		int end = name.length();
		while (end > 0 && (Character.isDigit(name.charAt(end - 1)) || name.charAt(end - 1) == '-' || name.charAt(end - 1) == '#' || name.charAt(end - 1) == ' ')) {
			end--;
		}
		return end == 0 ? name : name.substring(0, end);
	}
}
