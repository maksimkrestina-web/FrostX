package dev.nitrogenium.engine;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RangesTest {
	@Test
	void takesAndJoins() {
		Ranges r = new Ranges(100);
		int a = r.take(40), b = r.take(40), c = r.take(20);
		assertEquals(0, r.free());
		assertEquals(0, r.take(1));
		assertEquals(0, r.at(a));
		assertEquals(40, r.at(b));
		assertEquals(80, r.at(c));
		r.give(a);
		r.give(c);
		assertEquals(2, r.pieces());
		assertEquals(0, r.take(60)); // free, but not in one piece
		r.give(b);
		assertEquals(1, r.pieces());
		assertEquals(0, r.at(r.take(100)));
		assertThrows(IllegalStateException.class, () -> r.give(0));
	}

	@Test
	void growsAtTheEnd() {
		Ranges r = new Ranges(10);
		r.take(8);
		r.grow(30);
		assertEquals(22, r.free());
		assertEquals(8, r.at(r.take(22)));
	}

	@Test
	void neverHandsOutAUnitTwice() {
		Random random = new Random(7);
		int size = 50_000;
		Ranges r = new Ranges(size);
		int[] owner = new int[size];
		List<Integer> held = new ArrayList<>();
		for (int step = 0; step < 40_000; step++) {
			if (held.isEmpty() || random.nextInt(100) < 55) {
				int n = 1 + random.nextInt(random.nextInt(10) == 0 ? 3000 : 60), range = r.take(n);
				if (range == 0) continue;
				assertNotEquals(0, range);
				assertEquals(n, r.size(range));
				for (int i = r.at(range); i < r.at(range) + n; i++) {
					assertEquals(0, owner[i]);
					owner[i] = range;
				}
				held.add(range);
			} else {
				int range = held.remove(random.nextInt(held.size()));
				for (int i = r.at(range); i < r.at(range) + r.size(range); i++) owner[i] = 0;
				r.give(range);
			}
		}
		for (int range : held) r.give(range);
		assertEquals(size, r.free());
		assertEquals(1, r.pieces());
	}
}
