package dev.nitrogenium.cpu;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.NativeLong;
import dev.nitrogenium.Nitrogenium;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Which processor core the calling thread runs on, and a way to keep it off the slow ones.
 * <p>
 * A phone has slow and fast cores, and the system moves threads between them by load. A slow core
 * needs two to four times as long for the same work, so a render thread that lands there for a
 * moment makes a long frame although nothing in the game changed. Uses the C library through JNA,
 * which Minecraft ships; where that does not work everything here just reports "unknown".
 */
public final class Cores {
	private interface LibC extends Library {
		int sched_getcpu();

		int sched_getaffinity(int pid, NativeLong size, long[] mask);

		int sched_setaffinity(int pid, NativeLong size, long[] mask);
	}

	private static final int WORDS = 16; // 1024 cores, the size of cpu_set_t
	private static final NativeLong SIZE = new NativeLong(WORDS * 8L);
	private static LibC libc;
	private static boolean loaded;
	private static long[] maxKhz;

	private Cores() {
	}

	private static synchronized LibC libc() {
		if (!loaded) {
			loaded = true;
			try {
				if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")) libc = Native.load("c", LibC.class);
			} catch (Throwable t) {
				Nitrogenium.LOGGER.info("[Nitrogenium] Core information not available: {}", t.toString());
			}
		}
		return libc;
	}

	/** Core the calling thread is on, or -1. */
	public static int current() {
		LibC c = libc();
		if (c == null) return -1;
		try {
			return c.sched_getcpu();
		} catch (Throwable t) {
			libc = null; // a C library without this function: do not ask again
			return -1;
		}
	}

	private static long[] maxKhz() {
		if (maxKhz == null) {
			long[] f = new long[Math.min(64, Runtime.getRuntime().availableProcessors())];
			for (int i = 0; i < f.length; i++) f[i] = read("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
			maxKhz = f;
		}
		return maxKhz;
	}

	private static long read(String file) {
		try {
			return Long.parseLong(Files.readString(Path.of(file)).trim());
		} catch (Exception e) {
			return 0;
		}
	}

	/** Current clock of a core in MHz, 0 when the system does not tell. */
	public static int mhz(int core) {
		return core < 0 ? 0 : (int) (read("/sys/devices/system/cpu/cpu" + core + "/cpufreq/scaling_cur_freq") / 1000);
	}

	/** Bit per core that is not in the slowest group; 0 when all are alike or nothing is known. */
	static long fastMask(long[] maxKhz) {
		long slowest = Long.MAX_VALUE, fastest = 0;
		for (long f : maxKhz) {
			if (f <= 0) return 0;
			slowest = Math.min(slowest, f);
			fastest = Math.max(fastest, f);
		}
		if (slowest >= fastest * 0.9) return 0;
		long mask = 0;
		for (int i = 0; i < maxKhz.length; i++) if (maxKhz[i] > slowest) mask |= 1L << i;
		return mask;
	}

	/** Whether this device has slow cores that can be told apart. */
	public static boolean mixed() {
		return fastMask(maxKhz()) != 0;
	}

	/** Whether {@code core} belongs to the slowest group of a device with different cores. */
	public static boolean slow(int core) {
		long mask = fastMask(maxKhz());
		return mask != 0 && core >= 0 && core < 64 && (mask >>> core & 1) == 0;
	}

	/** Cores the calling thread may use, or null. */
	public static long[] affinity() {
		LibC c = libc();
		if (c == null) return null;
		try {
			long[] mask = new long[WORDS];
			c.sched_getaffinity(0, SIZE, mask);
			for (long w : mask) if (w != 0) return mask;
			return null;
		} catch (Throwable t) {
			return null;
		}
	}

	/** Limits the calling thread (and threads it starts from now on) to the given cores. */
	public static boolean setAffinity(long[] mask) {
		LibC c = libc();
		if (c == null || mask == null) return false;
		try {
			return c.sched_setaffinity(0, SIZE, Arrays.copyOf(mask, WORDS)) == 0;
		} catch (Throwable t) {
			return false;
		}
	}

	/** Keeps the calling thread on the fast cores it may use. Returns the cores it had before, or null if nothing changed. */
	public static long[] stayOnFast() {
		long[] before = affinity();
		if (before == null) return null;
		long fast = fastMask(maxKhz()) & before[0];
		if (fast == 0) return null;
		return setAffinity(new long[] {fast}) ? before : null;
	}
}
