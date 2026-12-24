package dev.nitrogenium.render.region;

import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RangeSetTest {
	@Test
	void mergesTouchingAndOverlappingRanges() {
		RangeSet r = new RangeSet();
		r.add(10, 20);
		r.add(30, 40);
		r.add(20, 30); // touches both: one range
		assertEquals(1, r.size());
		assertEquals(10, r.start(0));
		assertEquals(40, r.end(0));
		r.add(5, 12);
		assertEquals(5, r.start(0));
		assertEquals(1, r.size());
	}

	@Test
	void removeTrimsAndSplits() {
		RangeSet r = new RangeSet();
		r.add(0, 100);
		r.remove(40, 60);
		assertEquals(2, r.size());
		assertEquals(40, r.end(0));
		assertEquals(60, r.start(1));
		r.remove(0, 10);
		assertEquals(10, r.start(0));
		r.remove(90, 200);
		assertEquals(90, r.end(1));
		assertTrue(r.intersects(39, 41));
		assertFalse(r.intersects(40, 60));
		r.trimLast(70);
		assertEquals(70, r.end(1));
		r.trimLast(60);
		assertEquals(1, r.size());
	}

	@Test
	void matchesABitSetModel() {
		Random rnd = new Random(42);
		RangeSet r = new RangeSet();
		BitSet model = new BitSet();
		for (int step = 0; step < 20_000; step++) {
			int s = rnd.nextInt(500), e = s + rnd.nextInt(40);
			if (rnd.nextBoolean()) {
				r.add(s, e);
				model.set(s, e);
			} else {
				r.remove(s, e);
				model.clear(s, e);
			}
			if (step % 97 == 0) {
				BitSet actual = new BitSet();
				for (int i = 0; i < r.size(); i++) {
					assertTrue(r.start(i) < r.end(i), "empty range");
					if (i > 0) assertTrue(r.end(i - 1) < r.start(i), "ranges must be sorted and not touch");
					actual.set(r.start(i), r.end(i));
				}
				assertEquals(model, actual);
				int qs = rnd.nextInt(520), qe = qs + rnd.nextInt(30);
				assertEquals(model.get(qs, Math.max(qs, qe)).cardinality() > 0, r.intersects(qs, qe));
			}
		}
	}
}
