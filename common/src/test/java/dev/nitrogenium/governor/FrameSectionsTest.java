package dev.nitrogenium.governor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nitrogenium.governor.FrameSections.Part;
import org.junit.jupiter.api.Test;

class FrameSectionsTest {
	@Test
	void stepsBelongToTheirPart() {
		assertEquals(Part.ENTITIES, FrameSections.part("entities", Part.WORLD));
		assertEquals(Part.SKY, FrameSections.part("weather", Part.WORLD));
		assertEquals(Part.BUFFERS, FrameSections.part(FrameSections.BUFFER, Part.ENTITIES));
		// the tick has steps of the same names: they are game logic there, not drawing
		assertEquals(Part.TICK, FrameSections.part("entities", Part.TICK));
		assertEquals(Part.TEXTURES, FrameSections.part("textures", Part.TICK));
		assertEquals(Part.MOD, FrameSections.part("nitrogenium:repack", Part.CHUNKS));
		assertEquals(Part.WORLD, FrameSections.part("something new", Part.WORLD));
	}

	@Test
	void partsAddUpToTheFrame() {
		long from = System.nanoTime();
		FrameSections.frame(from);
		FrameSections.enter("level");
		FrameSections.enter("entities");
		FrameSections.pushUnnamed(); // one entity: counted, never timed
		FrameSections.push("texture"); // a step below it as well
		work(40); // far more than the others: a busy machine may stop any of them for some ms
		FrameSections.leave();
		FrameSections.leave();
		FrameSections.enter(FrameSections.BUFFER);
		work(2);
		FrameSections.leave();
		FrameSections.leave();
		FrameSections.leave();
		FrameSections.leave(); // one too many must not hurt
		work(1);
		long to = System.nanoTime();
		FrameSections.frame(to);
		float sum = 0;
		for (float f : FrameSections.copyLast()) sum += f;
		assertEquals((to - from) / 1e6, sum, 0.01);
		assertTrue(FrameSections.last(Part.ENTITIES) >= 40, "entities " + FrameSections.last(Part.ENTITIES));
		assertTrue(FrameSections.last(Part.BUFFERS) >= 2);
		assertTrue(FrameSections.last(Part.FRAME) >= 1);
		assertTrue(FrameSections.slowest(1, 1).startsWith("level>entities "), FrameSections.slowest(1, 1));
		// an empty frame has nothing left of the one before
		FrameSections.frame(System.nanoTime());
		assertEquals(0, FrameSections.last(Part.ENTITIES));
	}

	@Test
	void otherThreadsAreIgnored() throws InterruptedException {
		FrameSections.frame(System.nanoTime());
		Thread t = new Thread(() -> FrameSections.enter("entities"));
		t.start();
		t.join();
		work(1);
		FrameSections.frame(System.nanoTime());
		assertEquals(0, FrameSections.last(Part.ENTITIES));
	}

	@Test
	void aMarkIsCheap() {
		FrameSections.frame(System.nanoTime());
		for (int i = 0; i < 20; i++) FrameSections.markNanos();
		double ns = FrameSections.markNanos();
		System.out.println("one mark: " + ns + " ns");
		assertTrue(ns > 0 && ns < 5000, "one mark takes " + ns + " ns");
	}

	@Test
	void realPausesOfTheConcurrentCollectorCount() {
		assertTrue(GcMonitor.stopsGame("G1 Young Generation"));
		assertTrue(GcMonitor.stopsGame("G1 Concurrent GC")); // its Remark and Cleanup pauses
		assertFalse(GcMonitor.stopsGame("ZGC Major Cycles"));
	}

	private static void work(long ms) {
		long end = System.nanoTime() + ms * 1_000_000;
		while (System.nanoTime() < end) Thread.onSpinWait();
	}
}
