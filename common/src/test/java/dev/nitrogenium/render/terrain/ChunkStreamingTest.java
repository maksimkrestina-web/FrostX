package dev.nitrogenium.render.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkStreamingTest {
	@Test
	void backlogFactorIsSmoothAndCapped() {
		assertEquals(1.0, ChunkStreaming.backlogFactor(0), 1e-9);
		double prev = 1.0;
		for (int b = 1; b <= 1000; b++) {
			double f = ChunkStreaming.backlogFactor(b);
			assertTrue(f >= prev, "never falls as the backlog grows");
			assertTrue(f - prev < 0.01, "no step between neighbouring backlog sizes");
			prev = f;
		}
		assertEquals(3.0, ChunkStreaming.backlogFactor(10_000), 1e-9);
	}

	@Test
	void fastFlightPrioritisesTheAreaAhead() {
		long t = 1_000_000_000L;
		// flying +X at 40 blocks/s for half a second (60 fps)
		for (int i = 0; i <= 30; i++) ChunkStreaming.updateVelocity(i * 40.0 / 60.0, 100, 0, t + i * 16_666_667L);
		double camX = 30 * 40.0 / 60.0;
		double ahead = ChunkStreaming.priorityScore((int) camX + 24, 92, -8, camX, 100, 0);
		double behind = ChunkStreaming.priorityScore((int) camX - 40, 92, -8, camX, 100, 0);
		assertTrue(ahead < behind, "a section 24 blocks ahead comes before one 40 blocks behind");
		double far = ChunkStreaming.priorityScore((int) camX + 30, 92, -8, camX, 100, 0);
		double side = ChunkStreaming.priorityScore((int) camX - 8, 92, 22, camX, 100, 0);
		assertTrue(far < side, "the lookahead point counts as near while flying fast");

		// a teleport resets the velocity: no lookahead afterwards
		ChunkStreaming.updateVelocity(5000, 100, 0, t + 31 * 16_666_667L);
		ChunkStreaming.updateVelocity(5000, 100, 0, t + 32 * 16_666_667L);
		double a2 = ChunkStreaming.priorityScore(5000 + 30, 92, -8, 5000, 100, 0);
		double s2 = ChunkStreaming.priorityScore(5000 - 8, 92, 22, 5000, 100, 0);
		assertTrue(a2 > s2, "standing still: plain distance decides");
	}
}
