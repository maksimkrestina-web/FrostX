package dev.nitrogenium.render.vertex;

import org.lwjgl.system.MemoryUtil;

/**
 * The order in which see-through sides are drawn: the farthest first. The same order the game finds by comparing them with
 * each other; here they are dealt into heaps by the digits of their distance.
 */
public final class QuadOrder {
	private static final int DIGIT = 11, HEAPS = 1 << DIGIT, SMALL = 48;

	private QuadOrder() {
	}

	/**
	 * @param distance of each side; it is used up
	 * @return numbers of the sides, the greatest distance first, equal ones as they came
	 */
	public static int[] farthestFirst(float[] distance, int n) {
		int[] order = new int[n];
		if (n < SMALL) {
			for (int i = 0; i < n; i++) {
				float d = distance[i];
				int j = i;
				for (; j > 0 && distance[j - 1] < d; j--) {
					distance[j] = distance[j - 1];
					order[j] = order[j - 1];
				}
				distance[j] = d;
				order[j] = i;
			}
			return order;
		}
		int[] key = new int[n], otherKey = new int[n], other = new int[n], count = new int[HEAPS * 3];
		for (int i = 0; i < n; i++) {
			int bits = Float.floatToRawIntBits(distance[i]);
			// ascending keys for descending distances
			int k = ~(bits ^ (bits >> 31 | 0x80000000));
			key[i] = k;
			order[i] = i;
			count[k & HEAPS - 1]++;
			count[HEAPS + (k >>> DIGIT & HEAPS - 1)]++;
			count[HEAPS * 2 + (k >>> DIGIT * 2)]++;
		}
		for (int pass = 0; pass < 3; pass++) {
			int base = pass * HEAPS, shift = pass * DIGIT, at = 0;
			for (int h = base; h < base + HEAPS; h++) {
				int c = count[h];
				count[h] = at;
				at += c;
			}
			for (int i = 0; i < n; i++) {
				int k = key[i], to = count[base + (k >>> shift & HEAPS - 1)]++;
				otherKey[to] = k;
				other[to] = order[i];
			}
			int[] t = key;
			key = otherKey;
			otherKey = t;
			t = order;
			order = other;
			other = t;
		}
		return order;
	}

	/** Two triangles for each side, in this order. */
	public static void write(long p, int[] order, int n, boolean small) {
		for (int i = 0; i < n; i++) {
			int v = order[i] * 4;
			if (small) {
				MemoryUtil.memPutLong(p, v | (long) (v + 1) << 16 | (long) (v + 2) << 32 | (long) (v + 2) << 48);
				MemoryUtil.memPutInt(p + 8, v + 3 | v << 16);
				p += 12;
			} else {
				MemoryUtil.memPutLong(p, v | (long) (v + 1) << 32);
				MemoryUtil.memPutLong(p + 8, v + 2 | (long) (v + 2) << 32);
				MemoryUtil.memPutLong(p + 16, v + 3 | (long) v << 32);
				p += 24;
			}
		}
	}
}
