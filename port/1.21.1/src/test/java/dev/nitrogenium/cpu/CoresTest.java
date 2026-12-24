package dev.nitrogenium.cpu;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class CoresTest {
	@Test
	void slowGroup() {
		// Snapdragon 865: four small cores, three big ones, one bigger still
		assertEquals(0b11110000L, Cores.fastMask(new long[] {1804800, 1804800, 1804800, 1804800, 2419200, 2419200, 2419200, 2841600}));
		assertEquals(0, Cores.fastMask(new long[] {3000000, 3000000}));
		assertEquals(0, Cores.fastMask(new long[] {3000000, 2900000}));
		assertEquals(0, Cores.fastMask(new long[] {1800000, 0, 2800000}));
	}

	@Test
	void theThreadStaysWhereItIsPut() {
		Assumptions.assumeTrue(System.getProperty("os.name").contains("Linux"));
		long[] before = Cores.affinity();
		assertNotNull(before);
		int core = Cores.current();
		assertTrue(core >= 0 && core < 64);
		assertTrue(Cores.setAffinity(new long[] {1L << core}));
		assertEquals(core, Cores.current());
		assertEquals(1L << core, Cores.affinity()[0]);
		assertTrue(Cores.setAffinity(before));
		assertArrayEquals(before, Cores.affinity());
	}
}
