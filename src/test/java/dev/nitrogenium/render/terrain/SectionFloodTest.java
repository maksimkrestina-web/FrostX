package dev.nitrogenium.render.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SectionFloodTest {
	/** Against a straightforward fill, for sections from almost empty to almost full. */
	@Test
	void matchesPlainFill() {
		Random rnd = new Random(11);
		for (int round = 0; round < 300; round++) {
			BitSet opaque = new BitSet(4096);
			int percent = 5 + rnd.nextInt(90);
			for (int i = 0; i < 4096; i++) if (rnd.nextInt(100) < percent) opaque.set(i);
			SectionFlood flood = SectionFlood.of(opaque);
			BitSet seen = (BitSet) opaque.clone();
			for (int i = 0; i < 4096; i++) {
				assertEquals(seen.get(i), flood.visited(i));
				if (!seen.get(i)) assertEquals(plain(seen, i), flood.fill(i));
			}
		}
	}

	private static int plain(BitSet seen, int start) {
		int faces = 0;
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		queue.add(start);
		seen.set(start);
		while (!queue.isEmpty()) {
			int i = queue.poll(), x = i % 16, z = i / 16 % 16, y = i / 256;
			int[][] next = {{x, y - 1, z}, {x, y + 1, z}, {x, y, z - 1}, {x, y, z + 1}, {x - 1, y, z}, {x + 1, y, z}};
			for (int d = 0; d < 6; d++) {
				int[] p = next[d];
				if (p[0] < 0 || p[1] < 0 || p[2] < 0 || p[0] > 15 || p[1] > 15 || p[2] > 15) {
					faces |= 1 << d;
					continue;
				}
				int k = p[0] + p[2] * 16 + p[1] * 256;
				if (!seen.get(k)) {
					seen.set(k);
					queue.add(k);
				}
			}
		}
		return faces;
	}
}
