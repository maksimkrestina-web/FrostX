package dev.nitrogenium.render.cull;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CullingLimitsTest {
	@Test
	void blockEntityLimitHasHysteresis() {
		BlockEntityDistance.resetForTest();
		double limit = 32;
		// shown: hidden only beyond the limit
		assertFalse(BlockEntityDistance.beyond(31.9 * 31.9, limit, false));
		assertTrue(BlockEntityDistance.beyond(32.1 * 32.1, limit, false));
		// hidden: comes back only 1.5 blocks inside
		assertTrue(BlockEntityDistance.beyond(31.0 * 31.0, limit, true));
		assertFalse(BlockEntityDistance.beyond(30.4 * 30.4, limit, true));
	}

	@Test
	void blockEntityBudgetClosesInGraduallyAndReopens() {
		BlockEntityDistance.resetForTest();
		double limit = BlockEntityDistance.UNLIMITED;
		limit = BlockEntityDistance.nextLimit(limit, 2000, 60 * 60);
		assertEquals(60 * 0.96, limit, 1e-9);
		double prev = limit;
		for (int i = 0; i < 200; i++) {
			limit = BlockEntityDistance.nextLimit(limit, 2000, 60 * 60);
			assertTrue(limit <= prev && prev - limit <= prev * 0.04 + 1e-9, "at most 4 % per frame");
			prev = limit;
		}
		assertEquals(BlockEntityDistance.MIN_LIMIT, limit, 1e-9);
		// within budget but above 70 %: holds
		assertEquals(limit, BlockEntityDistance.nextLimit(limit, BlockEntityDistance.BUDGET * 8 / 10, 0), 1e-9);
		// light scene: widens by 2 % per frame until the controller switches off
		int frames = 0;
		while (limit < BlockEntityDistance.UNLIMITED && frames < 1000) {
			double next = BlockEntityDistance.nextLimit(limit, 10, 0);
			assertTrue(next >= limit);
			limit = next;
			frames++;
		}
		assertEquals(BlockEntityDistance.UNLIMITED, limit, 0);
		assertTrue(frames > 50, "reopens gradually, not at once");
	}

	@Test
	void particleCapIsSoft() {
		assertEquals(1.0, ParticleBudget.acceptance(0, 4000), 0);
		assertEquals(1.0, ParticleBudget.acceptance(3000, 4000), 0);
		assertEquals(0.5, ParticleBudget.acceptance(3500, 4000), 1e-9);
		assertEquals(0.0, ParticleBudget.acceptance(4000, 4000), 0);
		double prev = 1.0;
		for (int live = 3000; live <= 4000; live++) {
			double a = ParticleBudget.acceptance(live, 4000);
			assertTrue(a <= prev && prev - a < 0.002, "no step");
			prev = a;
		}
	}

	@Test
	void stableFractionIsStableAndSpread() {
		Object o = new Object();
		assertEquals(OcclusionCuller.stableFraction(o), OcclusionCuller.stableFraction(o), 0);
		int[] buckets = new int[10];
		for (int i = 0; i < 10_000; i++) {
			double f = OcclusionCuller.stableFraction(new Object());
			assertTrue(f >= 0 && f < 1);
			buckets[(int) (f * 10)]++;
		}
		for (int b : buckets) assertTrue(b > 700 && b < 1300, "roughly uniform: " + java.util.Arrays.toString(buckets));
	}
}
