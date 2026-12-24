package dev.nitrogenium.governor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GovernorPolicyTest {
	private static final float TARGET = 16.67f;
	private static final long WINDOW = 500_000_000L;

	/** Feeds {@code n} windows; returns the time after them. */
	private static long feed(GovernorPolicy p, long now, int n, float avg, float p99, float gc, float swap, boolean hot, boolean warm) {
		for (int i = 0; i < n; i++) {
			now += WINDOW;
			p.window(now, avg, p99, TARGET, gc, swap, hot, warm);
		}
		return now;
	}

	@Test
	void gpuBoundLowersOnlyTheGpuAxis() {
		GovernorPolicy p = new GovernorPolicy();
		long now = feed(p, 0, 6, 25f, 30f, 0f, 0.5f, false, false);
		assertTrue(p.gpu >= 1);
		assertEquals(0, p.cpu);
		assertEquals(GovernorPolicy.Bottleneck.GPU, p.bottleneck);
	}

	@Test
	void cpuAndGcLowerTheCpuAxis() {
		GovernorPolicy p = new GovernorPolicy();
		feed(p, 0, 6, 25f, 30f, 0f, 0.05f, false, false);
		assertTrue(p.cpu >= 1);
		assertEquals(0, p.gpu);

		GovernorPolicy g = new GovernorPolicy();
		feed(g, 0, 6, 12f, 14f, 0.12f, 0.5f, false, false);
		assertTrue(g.cpu >= 1);
		assertEquals(0, g.gpu);
		assertEquals(GovernorPolicy.Bottleneck.GC, g.bottleneck);
	}

	@Test
	void thermalLowersGpuAndBlocksRaising() {
		GovernorPolicy p = new GovernorPolicy();
		long now = feed(p, 0, 6, 25f, 30f, 0f, 0.05f, true, true);
		assertEquals(GovernorPolicy.Bottleneck.THERMAL, p.bottleneck);
		int gpu = p.gpu;
		assertTrue(gpu >= 1);
		// fast again but still warm: nothing is raised
		feed(p, now, 40, 8f, 10f, 0f, 0f, false, true);
		assertEquals(gpu, p.gpu);
	}

	@Test
	void dropCooldownIsRespected() {
		GovernorPolicy p = new GovernorPolicy();
		feed(p, 0, 2, 40f, 50f, 0f, 0f, false, false); // 1 s: two bad windows -> one step
		assertEquals(1, p.level());
		feed(p, 1_000_000_000L, 1, 40f, 50f, 0f, 0f, false, false); // 1.5 s since start, 0.5 s since change
		assertEquals(1, p.level());
	}

	@Test
	void inBetweenHoldsAndDoesNotCreep() {
		GovernorPolicy p = new GovernorPolicy();
		long now = feed(p, 0, 2, 30f, 40f, 0f, 0f, false, false);
		int level = p.level();
		assertEquals(1, level);
		// 95 % of the target: neither bad nor good, hours of it change nothing
		feed(p, now, 2000, TARGET * 0.95f, TARGET * 1.5f, 0f, 0f, false, false);
		assertEquals(level, p.level());
	}

	@Test
	void raisesUndoTheNewestStepFirst() {
		GovernorPolicy p = new GovernorPolicy();
		long now = feed(p, 0, 4, 30f, 40f, 0f, 0.5f, false, false); // GPU
		now = feed(p, now, 4, 30f, 40f, 0f, 0.0f, false, false); // then CPU
		assertTrue(p.gpu >= 1 && p.cpu >= 1);
		int gpu = p.gpu;
		int cpu = p.cpu;
		now = feed(p, now, GovernorPolicy.BASE_RAISE_WINDOWS + 4, 8f, 10f, 0f, 0f, false, false);
		assertEquals(cpu - 1, p.cpu);
		assertEquals(gpu, p.gpu);
	}

	@Test
	void prematureRaiseBacksOff() {
		GovernorPolicy p = new GovernorPolicy();
		long now = feed(p, 0, 2, 30f, 40f, 0f, 0f, false, false);
		assertEquals(1, p.level());
		now = feed(p, now, GovernorPolicy.BASE_RAISE_WINDOWS, 8f, 10f, 0f, 0f, false, false);
		assertEquals(0, p.level());
		// the raise was too early: frames are bad again right away
		now = feed(p, now, 4, 30f, 40f, 0f, 0f, false, false);
		assertEquals(1, p.level());
		assertEquals(GovernorPolicy.BASE_RAISE_WINDOWS * 2, p.raiseWindows);
		// one base-length good run is no longer enough
		feed(p, now, GovernorPolicy.BASE_RAISE_WINDOWS + 2, 8f, 10f, 0f, 0f, false, false);
		assertEquals(1, p.level());
	}

	@Test
	void oscillatingLoadSettles() {
		// load that is too heavy at level 0 and fine at level 1: the governor must not flap forever
		GovernorPolicy p = new GovernorPolicy();
		long now = 0;
		int changes = 0;
		int last = 0;
		for (int i = 0; i < 2400; i++) { // 20 minutes
			now += WINDOW;
			float avg = p.level() == 0 ? 22f : 12f;
			p.window(now, avg, avg * 1.2f, TARGET, 0f, 0f, false, false);
			if (p.level() != last) {
				changes++;
				last = p.level();
			}
		}
		// backoff 4 s, 8 s, ... up to 2 minutes between attempts: about one attempt per 2 minutes
		assertTrue(changes < 30, "changes " + changes);
		assertEquals(1, p.level());
	}

	@Test
	void uselessGpuAxisFallsBackToCpu() {
		GovernorPolicy p = new GovernorPolicy();
		p.gpuUseful = false;
		feed(p, 0, 6, 30f, 40f, 0f, 0.6f, false, false);
		assertEquals(0, p.gpu);
		assertTrue(p.cpu >= 1);
	}

	@Test
	void axesStopAtTheirMaximum() {
		GovernorPolicy p = new GovernorPolicy();
		feed(p, 0, 400, 80f, 100f, 0f, 0f, false, false);
		assertEquals(GovernorPolicy.AXIS_MAX, p.cpu);
		assertEquals(GovernorPolicy.AXIS_MAX, p.gpu);
	}
}
