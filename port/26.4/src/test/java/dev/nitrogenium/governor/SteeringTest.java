package dev.nitrogenium.governor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SteeringTest {
	private static final float TARGET = 1000f / 60;

	/** A made-up device: what a frame costs both sides, and what the screen allows. */
	private static final class Device {
		final Steering dials = new Steering();
		float cpu, gpu, limit;
		boolean hot;
		long now;
		int turns;

		Device(float cpu, float gpu, float limit) {
			this.cpu = cpu;
			this.gpu = gpu;
			this.limit = limit;
			dials.reach(0, 1, 0.5);
		}

		float busy() {
			return cpu * (1 - 0.08f * dials.taken[Steering.CPU]);
		}

		float frame() {
			double s = dials.scale();
			return (float) Math.max(limit, Math.max(busy(), gpu * (0.3 + 0.7 * s * s)));
		}

		void run(double seconds) {
			for (int i = 0; i < seconds * 2; i++) {
				float ms = frame();
				now += 500_000_000L;
				if (dials.halfSecond(now, ms, 1 - busy() / ms, TARGET, hot, hot)) turns++;
			}
		}
	}

	@Test
	void findsTheResolutionInAFewSeconds() {
		Device d = new Device(8, 28, 0);
		d.run(6);
		assertTrue(d.frame() <= TARGET * 1.1f, "still " + d.frame());
		assertEquals(0, d.dials.taken[Steering.CPU], "the processor had time to spare");
		// and takes no more than needed: three steps more pixels would be too many
		double s = d.dials.scale() + 3 * Steering.STEP;
		assertTrue(d.gpu * (0.3 + 0.7 * s * s) > TARGET * 1.04, "too blurry: " + d.dials.scale());
	}

	@Test
	void aSlowProcessorKeepsTheResolution() {
		Device d = new Device(21, 9, 0);
		d.run(20);
		assertEquals(1, d.dials.scale(), 1e-9);
		assertTrue(d.dials.taken[Steering.CPU] >= 2);
		assertTrue(d.frame() <= TARGET * 1.1f);
	}

	@Test
	void aScreenThatIsSlowerThanTheTargetCostsNothing() {
		// the system shows 40 pictures a second and nobody can change that
		Device d = new Device(6, 9, 25);
		int spoilt = 0;
		for (int i = 0; i < 600; i++) {
			d.run(1);
			if (d.dials.taken[0] + d.dials.taken[1] > 0) spoilt++;
		}
		assertTrue(spoilt < 60, "spoilt for " + spoilt + " of 600 seconds");
	}

	@Test
	void givesEverythingBackAtTheLimitOfTheScreen() {
		Device d = new Device(8, 28, TARGET);
		d.run(20);
		assertTrue(d.dials.taken[Steering.GPU] > 0);
		d.gpu = 9;
		d.run(60);
		assertEquals(1, d.dials.scale(), 1e-9);
	}

	@Test
	void aLoadThatOnlyJustFitsDoesNotSwing() {
		Device d = new Device(6, 19.5f, TARGET);
		d.run(20 * 60);
		assertTrue(d.turns < 80, d.turns + " turns in 20 minutes");
		assertTrue(d.frame() <= TARGET * 1.1f || d.dials.scale() > 0.85);
	}

	@Test
	void nothingIsGivenBackWhileHot() {
		Device d = new Device(8, 28, 0);
		d.run(10);
		int taken = d.dials.taken[Steering.GPU];
		d.hot = true;
		d.gpu = 5;
		d.run(60);
		assertEquals(taken, d.dials.taken[Steering.GPU]);
		d.hot = false;
		d.run(60);
		assertEquals(0, d.dials.taken[Steering.GPU]);
	}

	@Test
	void shadersGoFirstAndNewLimitsStartOver() {
		Device d = new Device(8, 28, 0);
		d.dials.reach(1, 1, 0.5);
		d.run(1.5);
		assertEquals(1, d.dials.taken[Steering.GPU]);
		assertEquals(1, d.dials.scale(), 1e-9);
		d.run(6);
		assertTrue(d.dials.scale() < 0.9);
		d.dials.reach(1, 0.8, 0.8);
		assertEquals(0, d.dials.taken[Steering.GPU]);
		assertEquals(0.8, d.dials.scale(), 1e-9);
		d.run(30);
		assertEquals(0.8, d.dials.scale(), 1e-9, "no resolution to take");
	}

	@Test
	void hopelessIsHopeless() {
		Device d = new Device(90, 90, 0);
		d.run(120);
		assertTrue(d.dials.taken[Steering.CPU] <= Steering.MOST_CPU && d.dials.scale() >= 0.5 - 1e-9);
	}
}
