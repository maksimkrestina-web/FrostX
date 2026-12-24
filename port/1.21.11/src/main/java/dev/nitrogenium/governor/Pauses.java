package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * The time the game stands still for the garbage collector. Asking the JVM for it costs more than everything else that is
 * noted down about a frame, so {@link Pace} asks after a long frame and twice a second, not every time.
 */
final class Pauses {
	private static final GarbageCollectorMXBean[] collectors = find();
	private static long seen = total();

	private Pauses() {
	}

	private static GarbageCollectorMXBean[] find() {
		List<GarbageCollectorMXBean> all = List.of(), stops = new ArrayList<>();
		try {
			all = ManagementFactory.getGarbageCollectorMXBeans();
		} catch (Throwable t) {
			// some Java builds for phones come without this part: no pauses are known then
		}
		StringBuilder names = new StringBuilder();
		for (GarbageCollectorMXBean c : all) {
			boolean stop = stopsTheGame(c.getName());
			if (stop) stops.add(c);
			names.append(names.isEmpty() ? "" : ", ").append(c.getName()).append(stop ? "" : " (beside the game)");
		}
		StringBuilder set = new StringBuilder();
		try {
			for (String a : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
				if (a.startsWith("-XX") || a.startsWith("-Xm") || a.startsWith("-Xs")) set.append(' ').append(a);
			}
		} catch (Throwable t) {
			// not known
		}
		Nitrogenium.LOGGER.info("[Nitrogenium] Garbage collector: {}; heap up to {} MB; arguments:{}", names.isEmpty() ? "unknown" : names,
				Runtime.getRuntime().maxMemory() >> 20, set.isEmpty() ? " none" : set);
		return stops.toArray(new GarbageCollectorMXBean[0]);
	}

	/** Concurrent collectors report the time they worked beside the running game too; that is no pause. */
	static boolean stopsTheGame(String name) {
		return name != null && !name.contains("Concurrent") && !name.endsWith("Cycles");
	}

	private static long total() {
		long sum = 0;
		for (GarbageCollectorMXBean c : collectors) sum += Math.max(0, c.getCollectionTime());
		return sum;
	}

	/** Milliseconds of pauses since the last call. */
	static long since() {
		long now = total(), d = now - seen;
		seen = now;
		return Math.max(0, d);
	}
}
