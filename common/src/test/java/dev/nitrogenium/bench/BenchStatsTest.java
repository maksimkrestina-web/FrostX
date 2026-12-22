package dev.nitrogenium.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nitrogenium.bench.BenchStats.Verdict;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class BenchStatsTest {
	@Test
	void frameRates() {
		float[] ms = new float[200];
		Arrays.fill(ms, 10f);
		ms[17] = 50f;
		ms[90] = 30f;
		assertEquals(200 * 1000.0 / (198 * 10 + 80), BenchStats.fps(ms, 200), 1e-6);
		assertEquals(25, BenchStats.low1(ms, 200), 1e-6); // the two slowest: 80 ms together
		assertEquals(10, BenchStats.median(ms, 200), 1e-6);
		assertEquals(0, BenchStats.fps(ms, 0));
	}

	@Test
	void differenceMustBeatTheSpread() {
		assertEquals(Verdict.FASTER, BenchStats.verdict(50, 52, 70, 71));
		assertEquals(Verdict.SLOWER, BenchStats.verdict(70, 71, 50, 52));
		// +10 %, but the same setting already differed by 18 % between its two runs
		assertEquals(Verdict.SAME, BenchStats.verdict(50, 60, 60, 61));
	}

	@Test
	void screenLimit() {
		assertEquals(Verdict.CAPPED, BenchStats.verdict(59.9, 60, 60, 59.8));
		assertTrue(BenchStats.capped(119.5));
		assertFalse(BenchStats.capped(75));
		// off the limit on one side only: a real gain
		assertEquals(Verdict.FASTER, BenchStats.verdict(45, 46, 60, 60));
	}
}
