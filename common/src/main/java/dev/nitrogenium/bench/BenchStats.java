package dev.nitrogenium.bench;

import java.util.Arrays;

/** Statistics of one or more measured stretches. Pure arithmetic, no game classes. */
public final class BenchStats {
	/** What the comparison is worth. */
	public enum Verdict { FASTER, SLOWER, SAME, CAPPED }

	private static final int[] REFRESH = {30, 60, 90, 120, 144, 165, 240};

	private BenchStats() {
	}

	/** Frames per second over the whole stretch: frames divided by the time they took. */
	public static double fps(float[] ms, int n) {
		double sum = 0;
		for (int i = 0; i < n; i++) sum += ms[i];
		return sum > 0 ? n * 1000.0 / sum : 0;
	}

	/** Frame rate of the slowest 1 % of the frames (at least one). */
	public static double low1(float[] ms, int n) {
		if (n == 0) return 0;
		float[] s = Arrays.copyOf(ms, n);
		Arrays.sort(s);
		int k = Math.max(1, n / 100);
		double sum = 0;
		for (int i = n - k; i < n; i++) sum += s[i];
		return k * 1000.0 / sum;
	}

	/**
	 * Time that 99 % of the frames stay under. Unlike {@link #low1} a single hitch cannot move it: one
	 * 80 ms frame in a run of 1300 takes a fifth off the "1 % low" and leaves this alone.
	 */
	public static double p99(float[] ms, int n) {
		if (n == 0) return 0;
		float[] s = Arrays.copyOf(ms, n);
		Arrays.sort(s);
		return s[Math.max(0, n - 1 - n / 100)];
	}

	/** Columns of the per-frame table; {@link #tail} averages them. */
	static final int MS = 0, GC = 1, SWAP = 2, CHUNKS = 3, WORLD = 4, TICK = 5, CPU = 6, SLOW_CORE = 7, MHZ = 8, COLUMNS = 9;

	/**
	 * What usual and slow frames are made of: [0] the average of all frames, [1] of the slowest 1 %.
	 * Frames stopped by the garbage collector are left out of the second: they are counted as hitches
	 * and would hide everything else. A clock of 0 means "not read" and is skipped.
	 */
	static double[][] tail(float[][] table, int n) {
		double[][] out = new double[2][COLUMNS];
		if (n == 0) return out;
		Integer[] order = new Integer[n];
		for (int i = 0; i < n; i++) order[i] = i;
		Arrays.sort(order, (a, b) -> Float.compare(table[MS][b], table[MS][a]));
		int want = Math.max(1, n / 100), slow = 0;
		int[] clocks = new int[2];
		for (int o = 0; o < n; o++) {
			int i = order[o];
			boolean tail = slow < want && table[GC][i] < 0.4f * table[MS][i];
			if (tail) slow++;
			for (int c = 0; c < COLUMNS; c++) {
				out[0][c] += table[c][i];
				if (tail) out[1][c] += table[c][i];
			}
			if (table[MHZ][i] > 0) {
				clocks[0]++;
				if (tail) clocks[1]++;
			}
		}
		for (int c = 0; c < COLUMNS; c++) {
			out[0][c] /= c == MHZ ? Math.max(1, clocks[0]) : n;
			out[1][c] /= c == MHZ ? Math.max(1, clocks[1]) : Math.max(1, slow);
		}
		return out;
	}

	static String describe(double[] f) {
		StringBuilder s = new StringBuilder(String.format(java.util.Locale.ROOT, "%.1f ms (tick %.1f, world %.1f, chunks %.1f, swap %.1f, cpu %.1f",
				f[MS], f[TICK], f[WORLD], f[CHUNKS], f[SWAP], f[CPU]));
		if (f[SLOW_CORE] >= 0) s.append(String.format(java.util.Locale.ROOT, ", slow core %.0f%%", f[SLOW_CORE] * 100));
		if (f[MHZ] > 0) s.append(String.format(java.util.Locale.ROOT, ", %.0f MHz", f[MHZ]));
		return s.append(')').toString();
	}

	public static double median(float[] ms, int n) {
		if (n == 0) return 0;
		float[] s = Arrays.copyOf(ms, n);
		Arrays.sort(s);
		return n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2.0;
	}

	/** Change in percent from {@code before} to {@code after}. */
	public static double change(double before, double after) {
		return before > 0 ? (after / before - 1) * 100 : 0;
	}

	/** How far two runs of the same thing lie apart, in percent: anything smaller is not a result. */
	public static double noise(double off1, double off2, double on1, double on2) {
		return Math.max(spread(off1, off2), spread(on1, on2));
	}

	private static double spread(double a, double b) {
		double mean = (a + b) / 2;
		return mean > 0 ? Math.abs(a - b) / mean * 100 : 0;
	}

	/** The screen, not the game, sets the pace: a frame rate that sits exactly on a refresh rate. */
	public static boolean capped(double fps) {
		for (int r : REFRESH) if (Math.abs(fps - r) <= r * 0.015) return true;
		return false;
	}

	public static Verdict verdict(double off1, double off2, double on1, double on2) {
		double off = (off1 + off2) / 2, on = (on1 + on2) / 2;
		double change = change(off, on);
		if (Math.abs(change) < 3 && capped(off) && capped(on)) return Verdict.CAPPED;
		if (Math.abs(change) <= Math.max(2, noise(off1, off2, on1, on2))) return Verdict.SAME;
		return change > 0 ? Verdict.FASTER : Verdict.SLOWER;
	}
}
