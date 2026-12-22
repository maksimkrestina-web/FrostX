package dev.nitrogenium.cpu.threading;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThreadBudgetTest {
	@Test
	void phones() {
		// 8 cores, 4 performance cores, 3 reserved: 4 left, capped by performance cores
		assertEquals(4, ThreadBudget.compute(8, 4, true, 3, 0));
		// 8 cores, 2 performance cores: half the cores
		assertEquals(4, ThreadBudget.compute(8, 2, true, 3, 0));
		// 4-core SoC: a single worker, never two next to render and server threads
		assertEquals(1, ThreadBudget.compute(4, 4, true, 3, 0));
		// 6 cores and up keep at least two
		assertEquals(2, ThreadBudget.compute(6, 2, true, 4, 0));
		// big tablets are capped
		assertEquals(ThreadBudget.ANDROID_MAX, ThreadBudget.compute(12, 12, true, 1, 0));
		// unknown big core count
		assertEquals(5, ThreadBudget.compute(8, 0, true, 3, 0));
	}

	@Test
	void desktops() {
		assertEquals(1, ThreadBudget.compute(1, 0, false, 3, 0));
		assertEquals(1, ThreadBudget.compute(2, 0, false, 3, 0));
		assertEquals(3, ThreadBudget.compute(4, 0, false, 3, 0)); // same as vanilla
		assertEquals(6, ThreadBudget.compute(8, 0, false, 3, 0));
		assertEquals(13, ThreadBudget.compute(16, 0, false, 3, 0));
		assertEquals(ThreadBudget.DESKTOP_MAX, ThreadBudget.compute(64, 0, false, 3, 0));
	}

	@Test
	void overrideLeavesOneCore() {
		assertEquals(3, ThreadBudget.compute(4, 4, true, 3, 8));
		assertEquals(2, ThreadBudget.compute(16, 0, false, 3, 2));
		assertEquals(1, ThreadBudget.compute(1, 0, false, 3, 4));
	}
}
