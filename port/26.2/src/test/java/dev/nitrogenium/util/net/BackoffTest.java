package dev.nitrogenium.util.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackoffTest {
	@Test
	void doublesAndCaps() {
		assertEquals(5, Backoff.delaySeconds(0, 0.5));
		assertEquals(10, Backoff.delaySeconds(1, 0.5));
		assertEquals(20, Backoff.delaySeconds(2, 0.5));
		assertEquals(40, Backoff.delaySeconds(3, 0.5));
		assertEquals(60, Backoff.delaySeconds(4, 0.5));
		assertEquals(60, Backoff.delaySeconds(99, 0.5));
	}

	@Test
	void spreadStaysWithinTenPercent() {
		for (int a = 0; a < 6; a++) {
			int mid = Backoff.delaySeconds(a, 0.5);
			int lo = Backoff.delaySeconds(a, 0.0), hi = Backoff.delaySeconds(a, 0.999);
			assertTrue(lo >= Math.max(3, Math.floor(mid * 0.9)) && hi <= Math.ceil(mid * 1.1) + 1);
		}
	}
}
