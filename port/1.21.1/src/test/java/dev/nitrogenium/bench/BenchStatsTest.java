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

	@Test
	void oneHitchMovesTheLowButNotThe99thPercentile() {
		float[] ms = new float[1300];
		Arrays.fill(ms, 9f);
		for (int i = 0; i < 40; i++) ms[i * 30] = 14f;
		double low = BenchStats.low1(ms, 1300), p99 = BenchStats.p99(ms, 1300);
		ms[700] = 80f;
		assertTrue(BenchStats.low1(ms, 1300) < low * 0.8);
		assertEquals(p99, BenchStats.p99(ms, 1300), 1e-6);
	}

	@Test
	void hitchesNameTheirCause() {
		// the real frames of a phone log
		Hitch h = new Hitch();
		h.ms = 80.5f;
		h.swap = 64.8f;
		h.tick = 7.2f;
		h.world = 4.9f;
		assertEquals(Hitch.Cause.GPU, h.cause());
		h = new Hitch();
		h.ms = 97.6f;
		h.world = 95.3f;
		assertEquals(Hitch.Cause.OTHER, h.cause());
		h.cpu = 4;
		assertEquals(Hitch.Cause.WAITING, h.cause());
		h = new Hitch();
		h.ms = 52.3f;
		h.gc = 45;
		assertEquals(Hitch.Cause.MEMORY, h.cause());
		assertTrue(Hitch.is(80, 9));
		assertFalse(Hitch.is(24, 5));
		assertFalse(Hitch.is(60, 40));
	}

	@Test
	void slowFramesAreTakenApartWithoutGarbageCollection() {
		float[][] t = new float[BenchStats.COLUMNS][300];
		Arrays.fill(t[BenchStats.MS], 10f);
		Arrays.fill(t[BenchStats.WORLD], 4f);
		t[BenchStats.MS][5] = 60f;
		t[BenchStats.GC][5] = 50f;
		for (int i : new int[] {20, 120, 220}) {
			t[BenchStats.MS][i] = 20f;
			t[BenchStats.WORLD][i] = 12f;
			t[BenchStats.SLOW_CORE][i] = 1f;
		}
		t[BenchStats.MHZ][20] = 1800f;
		t[BenchStats.MHZ][0] = 2800f;
		double[][] f = BenchStats.tail(t, 300);
		assertEquals(20, f[1][BenchStats.MS], 1e-6);
		assertEquals(12, f[1][BenchStats.WORLD], 1e-6);
		assertEquals(1, f[1][BenchStats.SLOW_CORE], 1e-6);
		assertEquals(1800, f[1][BenchStats.MHZ], 1e-6);
		assertEquals(0.01, f[0][BenchStats.SLOW_CORE], 1e-6);
		assertEquals(2300, f[0][BenchStats.MHZ], 1e-6);
		assertTrue(BenchStats.describe(f[1]).contains("slow core 100%"));
	}

	@Test
	void aSpoiledRunIsNotSoldAsAGain() {
		// a phone report: the world was still loading in the first run, and one run hit 120 Hz
		BenchResult r = new BenchResult();
		r.runs = new double[] {97.2, 120.2, 102.1, 107.7};
		r.p99s = new double[] {41.2, 10.5, 12.7, 12.9};
		assertEquals(Verdict.SAME, r.verdict());
		assertTrue(r.partlyCapped());
		assertTrue(r.p99Noise() > 57);
		r.runs = new double[] {84.3, 102, 102, 83.1};
		assertFalse(r.partlyCapped());
	}
}
