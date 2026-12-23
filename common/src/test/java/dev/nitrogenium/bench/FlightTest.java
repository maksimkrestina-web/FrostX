package dev.nitrogenium.bench;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nitrogenium.governor.FrameSections.Part;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class FlightTest {
	@Test
	void theLaneCrossesNoKnownRegion() {
		// explored: 5x5 regions around the start
		Lane.Known known = (rx, rz) -> Math.abs(rx) <= 2 && Math.abs(rz) <= 2;
		Lane l = Lane.find(100, -40, 2400, 288, 200, known);
		assertNotNull(l);
		for (int way = 0; way <= 2400; way += 16) {
			for (int side = -288; side <= 288; side += 16) {
				int x = l.x() + l.dx() * way + l.dz() * side, z = l.z() + l.dz() * way + l.dx() * side;
				assertTrue(!known.region(Math.floorDiv(x, 512), Math.floorDiv(z, 512)), x + " " + z);
			}
		}
		assertNull(Lane.find(0, 0, 2400, 288, 50, (rx, rz) -> true));
	}

	@Test
	void theViewFollowsTheLane() {
		assertEquals(-90, new Lane(0, 0, 1, 0).yaw());
		assertEquals(90, new Lane(0, 0, -1, 0).yaw());
		assertEquals(0, new Lane(0, 0, 0, 1).yaw());
		assertEquals(180, new Lane(0, 0, 0, -1).yaw());
	}

	private static Hitch hitch(float ms, Object... parts) {
		Hitch h = new Hitch();
		h.ms = ms;
		h.cpu = ms;
		h.parts = new float[Part.values().length];
		for (int i = 0; i < parts.length; i += 2) h.parts[((Part) parts[i]).ordinal()] = ((Number) parts[i + 1]).floatValue();
		return h;
	}

	private static double[] usual() {
		double[] u = new double[Part.values().length];
		u[Part.CHUNKS.ordinal()] = 6;
		u[Part.GPU.ordinal()] = 4;
		return u;
	}

	@Test
	void theCauseIsWhatTookLongerThanUsual() {
		Hitch h = hitch(34, Part.CHUNKS, 14, Part.HUD, 13, Part.GPU, 4, Part.FRAME, 3);
		h.judge(usual());
		assertEquals(Hitch.Cause.HUD, h.cause()); // chunks took longer, but only 8 ms more than always
		h = hitch(120, Part.CHUNKS, 60, Part.TICK, 50, Part.GPU, 10);
		h.gc = 70;
		h.stopped = 75;
		h.judge(usual());
		assertEquals(Hitch.Cause.MEMORY, h.cause()); // whichever step it fell into
		h.gc = 0;
		h.judge(usual());
		assertEquals(Hitch.Cause.SYSTEM, h.cause());
		h.stopped = 0;
		h.judge(usual());
		assertEquals(Hitch.Cause.CHUNKS, h.cause());
		h = hitch(100, Part.WORLD, 90, Part.CHUNKS, 6, Part.GPU, 4);
		h.judge(usual());
		assertEquals(Hitch.Cause.WORLD, h.cause());
		h.cpu = 8;
		h.judge(usual());
		assertEquals(Hitch.Cause.WAITING, h.cause());
	}

	@Test
	void everyPartHasACause() {
		for (Part p : Part.values()) {
			Hitch h = hitch(100, p, 100);
			h.judge(new double[Part.values().length]);
			assertEquals(p == Part.FRAME ? "OTHER" : p.name(), h.cause().name());
		}
	}

	@Test
	void totalsCountEveryHitchAlsoThoseNotKept() {
		BenchResult r = new BenchResult();
		List<Hitch> all = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			Hitch h = hitch(30 + i, Part.TICK, 30 + i);
			h.at = i;
			h.run = i % 3 == 0 ? 1 : 3;
			h.judge(usual());
			all.add(h);
		}
		r.take(all, 5);
		assertEquals(10, r.hitches.size());
		assertEquals(10, r.hitches(true, Hitch.Cause.TICK));
		assertEquals(20, r.hitches(false, null));
		assertEquals(59, r.hitches.stream().mapToDouble(h -> h.ms).max().orElse(0), 1e-6);
	}

	@Test
	void theWatchSeesAStuckThread() throws InterruptedException {
		StallWatch w = new StallWatch(Thread.currentThread());
		long from = System.nanoTime();
		w.frame(from);
		Thread.sleep(150);
		long to = System.nanoTime();
		w.stop();
		String doing = w.doing(from, to);
		assertNotNull(doing);
		assertTrue(doing.contains("FlightTest.theWatchSeesAStuckThread"), doing);
	}
}
