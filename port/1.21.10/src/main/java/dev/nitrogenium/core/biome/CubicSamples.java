package dev.nitrogenium.core.biome;

import java.util.IdentityHashMap;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;

/**
 * Sky and fog colour are blended from 6x6x6 biome cells around the camera, three times per frame, with a
 * biome lookup and three short-lived vectors per cell. Which cells share a colour only changes when the camera
 * enters another cell, so each colour is asked for once and gets the summed weight of its cells: the same
 * weighted average, from one or two lookups. Render thread only.
 */
public final class CubicSamples {
	private static final double[] KERNEL = {0.0, 1.0, 4.0, 6.0, 4.0, 1.0, 0.0};
	private static final int SIZE = 6, CELLS = SIZE * SIZE * SIZE;
	/** Cells are compared again this often (nanoseconds) even if the camera rests. */
	private static final long KEEP = 500_000_000L;

	private static final class Groups {
		int x, y, z, count;
		long time;
		Object world;
		final byte[] group = new byte[CELLS];
		final int[] first = new int[8];
	}

	private static final IdentityHashMap<Class<?>, Groups> CACHE = new IdentityHashMap<>();
	private static final double[] WX = new double[SIZE], WY = new double[SIZE], WZ = new double[SIZE];
	private static final double[] WEIGHT = new double[8];
	private static final Vec3[] COLOR = new Vec3[8];

	private CubicSamples() {
	}

	/** The blended value, or null if the original has to do it (many colours, or cells not known yet). */
	public static Vec3 sample(Vec3 pos, CubicSampler.Vec3Fetcher fetcher, Object world) {
		int x = floor(pos.x), y = floor(pos.y), z = floor(pos.z);
		Groups g = CACHE.get(fetcher.getClass());
		if (g == null) {
			if (CACHE.size() > 32) CACHE.clear();
			CACHE.put(fetcher.getClass(), g = new Groups());
		}
		long now = System.nanoTime();
		if (g.world != world || g.x != x || g.y != y || g.z != z || g.time == 0 || now - g.time > KEEP) {
			g.world = world;
			g.x = x;
			g.y = y;
			g.z = z;
			g.time = now;
			group(g, fetcher);
		}
		if (g.count < 0) return null;
		if (g.count == 1) return fetch(g, 0, fetcher);
		double fx = pos.x - x, fy = pos.y - y, fz = pos.z - z;
		for (int i = 0; i < SIZE; i++) {
			WX[i] = lerp(fx, KERNEL[i + 1], KERNEL[i]);
			WY[i] = lerp(fy, KERNEL[i + 1], KERNEL[i]);
			WZ[i] = lerp(fz, KERNEL[i + 1], KERNEL[i]);
		}
		java.util.Arrays.fill(WEIGHT, 0, g.count, 0.0);
		double total = 0;
		for (int i = 0, c = 0; i < SIZE; i++) {
			for (int j = 0; j < SIZE; j++) {
				double wxy = WX[i] * WY[j];
				for (int k = 0; k < SIZE; k++, c++) {
					double w = wxy * WZ[k];
					WEIGHT[g.group[c]] += w;
					total += w;
				}
			}
		}
		double r = 0, gr = 0, b = 0;
		for (int n = 0; n < g.count; n++) {
			Vec3 v = fetch(g, n, fetcher);
			r += v.x * WEIGHT[n];
			gr += v.y * WEIGHT[n];
			b += v.z * WEIGHT[n];
		}
		return new Vec3(r / total, gr / total, b / total);
	}

	private static void group(Groups g, CubicSampler.Vec3Fetcher fetcher) {
		int count = 0;
		for (int c = 0; c < CELLS; c++) {
			g.first[Math.min(count, 7)] = c;
			Vec3 v = fetch(g, Math.min(count, 7), fetcher);
			int n = 0;
			while (n < count && !(COLOR[n].x == v.x && COLOR[n].y == v.y && COLOR[n].z == v.z)) n++;
			if (n == count) {
				if (count == 7) { // more colours than it pays to tell apart
					count = -1;
					break;
				}
				COLOR[count++] = v;
			}
			g.group[c] = (byte) n;
		}
		if (count > 0) {
			// first cell of each group, in case the scratch slot above overwrote one
			java.util.Arrays.fill(g.first, -1);
			for (int c = CELLS - 1; c >= 0; c--) g.first[g.group[c]] = c;
		}
		g.count = count;
		java.util.Arrays.fill(COLOR, null);
	}

	private static Vec3 fetch(Groups g, int group, CubicSampler.Vec3Fetcher fetcher) {
		int c = g.first[group];
		return fetcher.fetch(g.x - 2 + c / 36, g.y - 2 + c / 6 % 6, g.z - 2 + c % 6);
	}

	private static double lerp(double t, double a, double b) {
		return a + t * (b - a);
	}

	private static int floor(double v) {
		return (int) Math.floor(v);
	}
}
