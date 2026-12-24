package dev.nitrogenium.cull;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParticlesTest {
	@Test
	void fewerNearTheLimit() {
		assertEquals(1, Particles.share(0, 1000));
		assertEquals(1, Particles.share(750, 1000));
		assertEquals(0.5, Particles.share(875, 1000), 1e-9);
		assertEquals(0, Particles.share(1000, 1000));
		assertEquals(0, Particles.share(5000, 1000));
	}

	@Test
	void numbersAreSpreadEvenly() {
		int low = 0;
		for (int i = 0; i < 4000; i++) {
			Object o = new Object();
			double n = Particles.number(o);
			assertTrue(n >= 0 && n < 1);
			assertEquals(n, Particles.number(o));
			if (n < 0.5) low++;
		}
		assertTrue(low > 1700 && low < 2300, "below a half: " + low);
	}
}
