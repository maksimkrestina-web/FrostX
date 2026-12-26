package dev.nitrogenium.film;

import java.util.ArrayList;
import java.util.List;

/**
 * The way of the camera: places set by hand, with a curve through them that is flown evenly, or a flight as the player has flown it,
 * with the shaking of the hand taken out. A place is x, y, z, turn and tilt.
 */
public final class Track {
	/** A flight is written down so often in a second. */
	public static final int OFTEN = 20;
	private static final int FINE = 48, LONGEST = OFTEN * 180;
	/** Turning by a degree counts as this many blocks, so that looking around in one place takes time too. */
	private static final double DEGREE = 0.12;
	/** Half a second to both sides is averaged. */
	private static final double SMOOTH = 0.28 * OFTEN;

	private final List<double[]> places = new ArrayList<>();
	private boolean flown;
	/** The curve in small steps, and how far it is to each of them. */
	private double[][] steps;
	private double[] far;

	public boolean flown() {
		return flown;
	}

	public int size() {
		return places.size();
	}

	public boolean empty() {
		return places.isEmpty();
	}

	public void clear() {
		places.clear();
		flown = false;
		steps = null;
	}

	/** A place set by hand; a flight before it is forgotten. */
	public void set(double x, double y, double z, double yaw, double pitch) {
		if (flown) clear();
		add(x, y, z, yaw, pitch);
	}

	public void removeLast() {
		if (flown) clear();
		else if (!places.isEmpty()) places.remove(places.size() - 1);
		steps = null;
	}

	/** One moment of a flight. False: it is long enough. */
	public boolean fly(double x, double y, double z, double yaw, double pitch) {
		if (!flown) clear();
		flown = true;
		if (places.size() >= LONGEST) return false;
		add(x, y, z, yaw, pitch);
		return true;
	}

	private void add(double x, double y, double z, double yaw, double pitch) {
		if (!places.isEmpty()) { // the short way round
			double last = places.get(places.size() - 1)[3];
			yaw = last + ((yaw - last) % 360 + 540) % 360 - 180;
		}
		places.add(new double[]{x, y, z, yaw, pitch});
		steps = null;
	}

	/** Takes away what stands still at both ends of a flight. */
	public void trim() {
		if (!flown || places.size() < 3) return;
		int from = 0, to = places.size() - 1;
		while (from < to - 1 && away(places.get(from), places.get(from + 1)) < 0.004) from++;
		while (to > from + 1 && away(places.get(to), places.get(to - 1)) < 0.004) to--;
		List<double[]> rest = new ArrayList<>(places.subList(from, to + 1));
		places.clear();
		places.addAll(rest);
		steps = null;
	}

	/** Seconds the flight took. */
	public double seconds() {
		return flown ? Math.max(0, places.size() - 1) / (double) OFTEN : 0;
	}

	/** Blocks from one end to the other. */
	public double length() {
		double sum = 0;
		for (int i = 1; i < places.size(); i++) {
			double[] a = places.get(i - 1), b = places.get(i);
			sum += Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
		}
		return sum;
	}

	private static double away(double[] a, double[] b) {
		double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
		return Math.sqrt(x * x + y * y + z * z) + DEGREE * Math.hypot(a[3] - b[3], a[4] - b[4]);
	}

	private void prepare() {
		int n = places.size();
		if (flown) {
			steps = new double[n][];
			int reach = (int) Math.ceil(SMOOTH * 2.5);
			for (int i = 0; i < n; i++) {
				// the same number to both sides, so that the ends stay where they are
				int r = Math.min(reach, Math.min(i, n - 1 - i));
				double[] sum = new double[5];
				double all = 0;
				for (int d = -r; d <= r; d++) {
					double w = Math.exp(-d * d / (2 * SMOOTH * SMOOTH));
					double[] p = places.get(i + d);
					for (int c = 0; c < 5; c++) sum[c] += p[c] * w;
					all += w;
				}
				for (int c = 0; c < 5; c++) sum[c] /= all;
				steps[i] = sum;
			}
			far = null;
			return;
		}
		int many = Math.max(1, (n - 1) * FINE + 1);
		steps = new double[many][];
		far = new double[many];
		for (int i = 0; i < many; i++) {
			int k = Math.min(i / FINE, Math.max(0, n - 2));
			double t = n < 2 ? 0 : (i - k * FINE) / (double) FINE;
			steps[i] = curve(places.get(Math.max(0, k - 1)), places.get(k), places.get(Math.min(n - 1, k + 1)), places.get(Math.min(n - 1, k + 2)), t);
			far[i] = i == 0 ? 0 : far[i - 1] + away(steps[i], steps[i - 1]);
		}
	}

	private static double[] curve(double[] a, double[] b, double[] c, double[] d, double t) {
		double[] r = new double[5];
		for (int i = 0; i < 5; i++) {
			r[i] = 0.5 * (2 * b[i] + (c[i] - a[i]) * t + (2 * a[i] - 5 * b[i] + 4 * c[i] - d[i]) * t * t + (3 * b[i] - a[i] - 3 * c[i] + d[i]) * t * t * t);
		}
		return r;
	}

	/** Starts and ends softly, even in between. */
	private static double soft(double u) {
		double e = 0.15, top = 1 / (1 - e);
		if (u < e) return top * u * u / (2 * e);
		if (u > 1 - e) return 1 - top * (1 - u) * (1 - u) / (2 * e);
		return top * (u - e / 2);
	}

	/** Where the camera is at that part of the film, 0 to 1. */
	public double[] at(double u) {
		if (steps == null) prepare();
		u = Math.max(0, Math.min(1, u));
		int n = steps.length;
		if (n == 1) return steps[0].clone();
		double f;
		if (far == null) {
			f = u * (n - 1);
		} else {
			double want = soft(u) * far[n - 1];
			int lo = 0, hi = n - 1;
			while (hi - lo > 1) {
				int m = lo + hi >>> 1;
				if (far[m] <= want) lo = m;
				else hi = m;
			}
			double gap = far[hi] - far[lo];
			f = lo + (gap < 1e-9 ? 0 : Math.min(1, (want - far[lo]) / gap));
		}
		int i = Math.min(n - 2, (int) f);
		double[] r = curve(steps[Math.max(0, i - 1)], steps[i], steps[i + 1], steps[Math.min(n - 1, i + 2)], f - i);
		r[4] = Math.max(-90, Math.min(90, r[4]));
		return r;
	}
}
