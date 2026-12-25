package dev.nitrogenium.mesh;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FloodTest {
	/** The same faces as going from block to block. */
	@Test
	void sameAsBlockByBlock() {
		Random r = new Random(5);
		Flood flood = new Flood();
		for (int n = 0; n < 300; n++) {
			long[] closed = new long[64];
			int share = r.nextInt(101);
			for (int i = 0; i < 4096; i++) if (r.nextInt(100) < share) closed[i >> 6] |= 1L << i;
			if (n % 3 == 0) for (int i = 0; i < 4096; i++) if ((i & 15) == n % 16 || (i >> 4 & 15) == n % 13) closed[i >> 6] |= 1L << i;
			assertEquals(plainly(closed), flood.links(closed), "section " + n);
		}
	}

	private static long plainly(long[] closed) {
		int full = 0;
		for (long w : closed) full += Long.bitCount(w);
		if (full < 256) return (1L << 36) - 1;
		boolean[] been = new boolean[4096];
		for (int i = 0; i < 4096; i++) been[i] = (closed[i >> 6] >>> i & 1) != 0;
		long links = 0;
		for (int start = 0; start < 4096; start++) {
			if (been[start]) continue;
			int faces = 0;
			ArrayDeque<Integer> todo = new ArrayDeque<>();
			todo.add(start);
			been[start] = true;
			while (!todo.isEmpty()) {
				int i = todo.poll(), x = i & 15, z = i >> 4 & 15, y = i >> 8;
				int[][] next = {{x, y - 1, z}, {x, y + 1, z}, {x, y, z - 1}, {x, y, z + 1}, {x - 1, y, z}, {x + 1, y, z}};
				for (int d = 0; d < 6; d++) {
					int[] k = next[d];
					if (((k[0] | k[1] | k[2]) & ~15) != 0) {
						faces |= 1 << d;
						continue;
					}
					int j = k[1] << 8 | k[2] << 4 | k[0];
					if (been[j]) continue;
					been[j] = true;
					todo.add(j);
				}
			}
			for (int a = 0; a < 6; a++) for (int b = 0; b < 6; b++) if ((faces >> a & faces >> b & 1) != 0) links |= 1L << a + 6 * b;
		}
		return links;
	}
}
