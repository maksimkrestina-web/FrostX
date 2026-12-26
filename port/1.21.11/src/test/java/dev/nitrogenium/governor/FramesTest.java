package dev.nitrogenium.governor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FramesTest {
	private long now = 1;

	@BeforeEach
	void clear() {
		Frames.clear();
		Frames.frame(now);
	}

	private void frame(double ms) {
		now += (long) (ms * 1e6);
		Frames.frame(now);
	}

	@Test
	void steadyFrames() {
		for (int i = 0; i < 600; i++) frame(10);
		assertEquals(100, Frames.fps(), 0.5);
		assertEquals(10, Frames.ms(), 0.05);
		assertEquals(10, Frames.median(), 0.2);
		assertEquals(100, Frames.low1(), 2);
	}

	@Test
	void theSlowestHundredthAgainstSorting() {
		Random random = new Random(5);
		double[] all = new double[2000];
		for (int i = 0; i < all.length; i++) frame(all[i] = Math.exp(random.nextGaussian() * 0.4) * 4);
		Arrays.sort(all);
		// those of the last ten seconds: everything here takes about nine
		assertTrue(Arrays.stream(all).sum() < 9_500, "the test itself");
		double sum = 0;
		for (int i = 1980; i < 2000; i++) sum += all[i];
		assertEquals(1000 / (sum / 20), Frames.low1(), 1000 / (sum / 20) * 0.03);
		assertEquals(1000 / ((all[1999] + all[1998]) / 2), Frames.low01(), 1000 / all[1998] * 0.03);
		assertEquals(all[1000], Frames.median(), all[1000] * 0.03);
		assertEquals(all[1899], Frames.p95(), all[1899] * 0.03);
	}

	@Test
	void tenSecondsLaterALongFrameIsForgotten() {
		frame(200);
		for (int i = 0; i < 500; i++) frame(5);
		assertTrue(Frames.low01() < 10);
		for (int i = 0; i < 2000; i++) frame(5);
		assertEquals(200, Frames.low01(), 5);
	}

	@Test
	void loadingDoesNotCount() {
		for (int i = 0; i < 100; i++) frame(10);
		frame(4000);
		for (int i = 0; i < 100; i++) frame(10);
		assertEquals(100, Frames.fps(), 1);
	}

	@Test
	void theNewestFramesInOrder() {
		for (int i = 1; i <= 1500; i++) frame(1 + i / 1000.0);
		float[] out = new float[4];
		assertEquals(4, Frames.recent(out));
		assertEquals(2.497, out[0], 1e-3);
		assertEquals(2.5, out[3], 1e-3);
	}

	@Test
	void onlyPausesOfTheGameCount() {
		assertTrue(Pauses.stopsTheGame("G1 Young Generation"));
		assertTrue(Pauses.stopsTheGame("ZGC Pauses"));
		assertFalse(Pauses.stopsTheGame("ZGC Cycles"));
		assertFalse(Pauses.stopsTheGame("G1 Concurrent GC"));
		assertFalse(Pauses.stopsTheGame(null));
	}
}
