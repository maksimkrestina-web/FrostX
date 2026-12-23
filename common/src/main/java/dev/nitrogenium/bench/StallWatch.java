package dev.nitrogenium.bench;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.LockSupport;

/**
 * A second pair of eyes during the moving benchmark. A small thread wakes up every few milliseconds:
 * <ul>
 * <li>when a frame already takes long, it notes what the render thread is doing right now, which also
 * names calls into the driver that no mark covers;</li>
 * <li>when it was itself not woken for much longer than asked, the whole game stood still: Java's
 * memory cleanup, or the system stopped the process.</li>
 * </ul>
 * Usual frames are not touched; looking at a slow one costs it well under a millisecond per look.
 */
final class StallWatch implements Runnable {
	private static final long SLEEP = 5_000_000L, LATE = 12_000_000L;
	/** A frame is looked at from this age on, and then again at this interval. */
	private static final long SLOW = 35_000_000L, AGAIN = 15_000_000L;
	private static final int MAX = 4000;

	/** One look at the render thread. */
	record Look(long at, String doing) {
	}

	private final Thread watched;
	private volatile boolean running = true;
	private volatile long frameStart;
	private final List<Look> looks = new ArrayList<>();
	private final List<long[]> stops = new ArrayList<>();

	StallWatch(Thread watched) {
		this.watched = watched;
		describe(watched.getStackTrace()); // loads what a look needs before it counts
		Thread t = new Thread(this, "Nitrogenium-StallWatch");
		t.setDaemon(true);
		t.start();
	}

	/** Render thread, start of every frame; 0 while nothing is measured. */
	void frame(long now) {
		frameStart = now;
	}

	void stop() {
		running = false;
	}

	@Override
	public void run() {
		long before = System.nanoTime(), lastLook = 0;
		while (running) {
			LockSupport.parkNanos(SLEEP);
			long now = System.nanoTime();
			if (now - before > SLEEP + LATE) add(stops, new long[]{before + SLEEP, now});
			before = now;
			long start = frameStart;
			if (start != 0 && now - start > SLOW && now - lastLook > AGAIN) {
				lastLook = now;
				String doing = describe(watched.getStackTrace());
				// the frame may have ended while its stack was taken
				if (frameStart == start) add(looks, new Look(now, doing));
				before = System.nanoTime();
			}
		}
	}

	private static <T> void add(List<T> list, T value) {
		synchronized (list) {
			if (list.size() < MAX) list.add(value);
		}
	}

	/** How long the whole game stood still between two moments, ms. */
	float stopped(long from, long to) {
		long sum = 0;
		synchronized (stops) {
			for (long[] s : stops) sum += Math.max(0, Math.min(to, s[1]) - Math.max(from, s[0]));
		}
		return sum / 1e6f;
	}

	/** What the render thread was seen doing most often between two moments, or null. */
	String doing(long from, long to) {
		String best = null;
		int bestCount = 0, all = 0;
		synchronized (looks) {
			for (int i = 0; i < looks.size(); i++) {
				Look a = looks.get(i);
				if (a.at() < from || a.at() > to) continue;
				all++;
				int n = 0;
				for (int j = i; j < looks.size() && looks.get(j).at() <= to; j++) if (looks.get(j).doing().equals(a.doing())) n++;
				if (n > bestCount) {
					bestCount = n;
					best = a.doing();
				}
			}
		}
		return best == null ? null : best + (all > 1 ? " (" + bestCount + "/" + all + ")" : "");
	}

	/** The innermost call and the next ones that belong to the game or a mod: "glDrawElements < GlRenderPass.draw < ...". */
	static String describe(StackTraceElement[] stack) {
		StringBuilder s = new StringBuilder();
		int shown = 0;
		for (int i = 0; i < stack.length && shown < 7; i++) {
			String type = stack[i].getClassName();
			boolean library = type.startsWith("java.") || type.startsWith("jdk.") || type.startsWith("sun.") || type.startsWith("org.lwjgl.");
			if (i > 0 && library) continue;
			if (shown++ > 0) s.append(" < ");
			s.append(type, type.lastIndexOf('.') + 1, type.length()).append('.').append(stack[i].getMethodName());
		}
		return s.toString();
	}
}
