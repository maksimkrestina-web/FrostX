package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.lang.management.ThreadMXBean;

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

	private static final int MAX_GROUPS = 64;

	/**
	 * Sampling loop. Thread ids are sorted so the previous round can be found by binary search in
	 * plain arrays; names are looked up (one {@code getThreadInfo} call) only for threads not seen
	 * before, and groups are summed in fixed arrays: no boxed maps per round. Rates use the measured
	 * time between samples, not the nominal interval.
	 */
	private static void loop(com.sun.management.ThreadMXBean bean) {
		long[] prevIds = new long[0];
		long[] prevBytes = new long[0];
		String[] prevNames = new String[0];
		String[] groupNames = new String[MAX_GROUPS];
		long[] groupBytes = new long[MAX_GROUPS];
		long prevNanos = System.nanoTime();
		while (true) {
			try {
				Thread.sleep(INTERVAL_MS);
			} catch (InterruptedException e) {
				return;
			}
			if (Boolean.getBoolean("nitrogenium.threadDump")) dumpThreads(bean);
			try {
				long now = System.nanoTime();
				double seconds = Math.max(0.001, (now - prevNanos) / 1.0e9);
				prevNanos = now;
				long[] ids = bean.getAllThreadIds();
				java.util.Arrays.sort(ids);
				long[] bytes = bean.getThreadAllocatedBytes(ids);
				String[] names = new String[ids.length];
				int unknown = 0;
				for (int i = 0; i < ids.length; i++) {
					int at = java.util.Arrays.binarySearch(prevIds, ids[i]);
					if (at >= 0) names[i] = prevNames[at];
					else unknown++;
				}
				if (unknown > 0) {
					long[] ask = new long[unknown];
					int[] where = new int[unknown];
					for (int i = 0, k = 0; i < ids.length; i++) {
						if (names[i] == null) {
							ask[k] = ids[i];
							where[k++] = i;
						}
					}
					// maxDepth 0: names only, no stack walk, so the JVM does not stop the world
					java.lang.management.ThreadInfo[] infos = bean.getThreadInfo(ask, 0);
					for (int k = 0; k < unknown; k++) {
						if (infos[k] != null) names[where[k]] = infos[k].getThreadName();
					}
				}
				int groups = 0;
				long total = 0;
				for (int i = 0; i < ids.length; i++) {
					if (bytes[i] < 0 || names[i] == null) continue;
					int at = java.util.Arrays.binarySearch(prevIds, ids[i]);
					if (at < 0) continue;
					long delta = Math.max(0, bytes[i] - prevBytes[at]);
					if (delta == 0) continue;
					total += delta;
					String g = group(names[i]);
					int gi = 0;
					while (gi < groups && !groupNames[gi].equals(g)) gi++;
					if (gi == groups) {
						if (groups == MAX_GROUPS) gi = MAX_GROUPS - 1; // lump the rest together
						else {
							groupNames[groups] = g;
							groupBytes[groups++] = 0;
						}
					}
					groupBytes[gi] += delta;
				}
				prevIds = ids;
				prevBytes = bytes;
				prevNames = names;
				if (total == 0) continue;
				StringBuilder sb = new StringBuilder();
				// top five by selection, no sorting of boxed entries
				for (int shown = 0; shown < 5 && shown < groups; shown++) {
					int best = shown;
					for (int j = shown + 1; j < groups; j++) if (groupBytes[j] > groupBytes[best]) best = j;
					long b = groupBytes[best];
					String n = groupNames[best];
					groupBytes[best] = groupBytes[shown];
					groupNames[best] = groupNames[shown];
					groupBytes[shown] = b;
					groupNames[shown] = n;
					sb.append(n).append(' ').append(mbPerSec(b, seconds)).append(" MB/s; ");
				}
				Nitrogenium.LOGGER.info("[Nitrogenium] Allocation {} MB/s total: {}", mbPerSec(total, seconds), sb.toString().trim());
			} catch (Throwable t) {
				return;
			}
		}
	}

	private static String mbPerSec(long bytes, double seconds) {
		double v = bytes / (1024.0 * 1024.0) / seconds;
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
