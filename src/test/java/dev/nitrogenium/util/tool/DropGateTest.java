package dev.nitrogenium.util.tool;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DropGateTest {
	@Test
	void secondPressDrops() {
		DropGate g = new DropGate();
		assertFalse(g.press(0, 1000));
		g.key(false);
		assertTrue(g.press(0, 1400));
		// and the one after that asks again
		g.key(false);
		assertFalse(g.press(0, 1500));
	}

	@Test
	void aHeldKeyIsOnePress() {
		DropGate g = new DropGate();
		assertFalse(g.press(0, 1000));
		for (int t = 1500; t < 6000; t += 30) {
			g.key(true);
			assertFalse(g.press(0, t));
		}
	}

	@Test
	void tooLateOrAnotherSlotAsksAgain() {
		DropGate g = new DropGate();
		assertFalse(g.press(0, 1000));
		g.key(false);
		assertFalse(g.press(1, 1100));
		g.key(false);
		assertFalse(g.press(1, 1100 + DropGate.WINDOW_MS + 1));
	}
}
