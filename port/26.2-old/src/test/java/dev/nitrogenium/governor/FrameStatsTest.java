package dev.nitrogenium.governor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameStatsTest {
	@Test
	void averageFpsIsFramesOverTime() {
		FrameTimeTracker t = new FrameTimeTracker();
		// 50 frames at 10 ms and 50 at 30 ms: 100 frames in 2 s = 50 FPS (not 1000 / mean of FPS values)
		for (int i = 0; i < 50; i++) t.add(10f);
		for (int i = 0; i < 50; i++) t.add(30f);
		t.compute(FrameTimeTracker.CAPACITY, Float.MAX_VALUE);
		assertEquals(100, t.computedFrames());
		assertEquals(50f, t.avgFps(), 1e-3f);
		assertEquals(20f, t.avgMs(), 1e-3f);
	}

	@Test
	void percentilesAndLows() {
		FrameTimeTracker t = new FrameTimeTracker();
		// 1000 frames: 1..1000 ms, shuffled order must not matter
		for (int i = 0; i < 1000; i++) t.add(((i * 389) % 1000) + 1);
		t.compute(FrameTimeTracker.CAPACITY, Float.MAX_VALUE);
		assertEquals(500f, t.medianMs(), 0f);
		assertEquals(950f, t.p95Ms(), 0f);
		assertEquals(990f, t.p99Ms(), 0f);
		assertEquals(1000f, t.worstMs(), 0f);
		// slowest 1 % = 991..1000 ms, mean 995.5 ms
		assertEquals(1000f / 995.5f, t.onePercentLowFps(), 1e-5f);
		// slowest 0.1 % of 1000 = the single slowest frame
		assertEquals(1f, t.pointOnePercentLowFps(), 1e-6f);
	}

	@Test
	void lowsNeedAtLeastOneFrame() {
		FrameTimeTracker t = new FrameTimeTracker();
		for (int i = 0; i < 20; i++) t.add(10f);
		t.add(40f);
		t.compute(FrameTimeTracker.CAPACITY, Float.MAX_VALUE);
		assertEquals(25f, t.onePercentLowFps(), 1e-4f);
		assertEquals(25f, t.pointOnePercentLowFps(), 1e-4f);
	}

	@Test
	void timeSpanLimitsTheWindow() {
		FrameTimeTracker t = new FrameTimeTracker();
		for (int i = 0; i < 100; i++) t.add(50f);
		for (int i = 0; i < 100; i++) t.add(10f);
		t.compute(FrameTimeTracker.CAPACITY, 1000f);
		assertEquals(100, t.computedFrames()); // the 100 newest frames are exactly 1 s
		assertEquals(100f, t.avgFps(), 1e-3f);
	}

	@Test
	void ringKeepsTheNewestFrames() {
		FrameTimeTracker t = new FrameTimeTracker();
		for (int i = 0; i < FrameTimeTracker.CAPACITY + 500; i++) t.add(i < 500 ? 999f : 5f);
		t.compute(FrameTimeTracker.CAPACITY, Float.MAX_VALUE);
		assertEquals(FrameTimeTracker.CAPACITY, t.computedFrames());
		assertEquals(5f, t.worstMs(), 0f);
		float[] out = new float[3];
		assertEquals(3, t.copyRecent(out));
		assertEquals(5f, out[2], 0f);
	}

	@Test
	void pausesAreIgnored() {
		FrameTimeTracker t = new FrameTimeTracker();
		t.onFrameStart(1_000_000_000L);
		t.onFrameStart(1_016_000_000L);
		t.onFrameStart(4_016_000_000L); // 3 s pause (window hidden)
		t.onFrameStart(4_032_000_000L);
		t.compute(FrameTimeTracker.CAPACITY, Float.MAX_VALUE);
		assertEquals(2, t.computedFrames());
		assertEquals(16f, t.avgMs(), 1e-3f);
	}

	@Test
	void concurrentCollectorBeansAreNotPauses() {
		assertTrue(GcMonitor.countsAsPause("G1 Young Generation"));
		assertTrue(GcMonitor.countsAsPause("G1 Old Generation"));
		assertTrue(GcMonitor.countsAsPause("ZGC Pauses"));
		assertTrue(GcMonitor.countsAsPause("ZGC Minor Pauses"));
		assertTrue(GcMonitor.countsAsPause("Shenandoah Pauses"));
		assertTrue(GcMonitor.countsAsPause("PS Scavenge"));
		assertFalse(GcMonitor.countsAsPause("G1 Concurrent GC"));
		assertFalse(GcMonitor.countsAsPause("ZGC Cycles"));
		assertFalse(GcMonitor.countsAsPause("ZGC Major Cycles"));
		assertFalse(GcMonitor.countsAsPause("Shenandoah Cycles"));
	}
}
