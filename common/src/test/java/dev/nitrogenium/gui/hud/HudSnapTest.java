package dev.nitrogenium.gui.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HudSnapTest {
	private final HudSnap.Axis a = new HudSnap.Axis();

	@Test
	void snapsToScreenEdgesAndCentre() {
		HudSnap.snap(a, 3, 50, 400, new int[0], 0, false);
		assertEquals(0, a.pos);
		assertEquals(0, a.guide);
		HudSnap.snap(a, 348, 50, 400, new int[0], 0, false);
		assertEquals(350, a.pos);
		HudSnap.snap(a, 177, 50, 400, new int[0], 0, false); // centre 202 -> 200
		assertEquals(175, a.pos);
		assertEquals(200, a.guide);
	}

	@Test
	void snapsToOtherPanels() {
		int[] others = {100, 60};
		HudSnap.snap(a, 163, 30, 400, others, 1, false); // own left 163 -> other right 160
		assertEquals(160, a.pos);
		assertEquals(160, a.guide);
	}

	@Test
	void neverLeavesTheScreen() {
		HudSnap.snap(a, -500, 50, 400, new int[0], 0, true);
		assertEquals(0, a.pos);
		HudSnap.snap(a, 9000, 50, 400, new int[0], 0, true);
		assertEquals(350, a.pos);
		HudSnap.snap(a, 10, 500, 400, new int[0], 0, true); // larger than the screen
		assertEquals(0, a.pos);
	}

	@Test
	void gridOnlyWithoutAGuide() {
		HudSnap.snap(a, 61, 30, 400, new int[0], 0, true);
		assertEquals(64, a.pos);
		assertEquals(-1, a.guide);
		HudSnap.snap(a, 61, 30, 400, new int[0], 0, false);
		assertEquals(61, a.pos);
	}
}
