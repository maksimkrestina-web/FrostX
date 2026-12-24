package dev.nitrogenium.render.vertex;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class QuadOrderTest {
	/** The same order as sorting by comparison, equal distances included. */
	@Test
	void sameAsComparing() {
		Random r = new Random(3);
		for (int n : new int[]{0, 1, 2, 7, 47, 48, 49, 300, 5000}) {
			for (int kind = 0; kind < 3; kind++) {
				float[] d = new float[n];
				for (int i = 0; i < n; i++) d[i] = kind == 0 ? r.nextFloat() * 900f : kind == 1 ? r.nextInt(5) : r.nextFloat() * 60f - 30f;
				int[] want = IntStream.range(0, n).boxed().sorted((a, b) -> Float.compare(d[b], d[a])).mapToInt(i -> i).toArray();
				assertArrayEquals(want, Arrays.copyOf(QuadOrder.farthestFirst(d.clone(), n), n), n + " sides of kind " + kind);
			}
		}
	}
}
