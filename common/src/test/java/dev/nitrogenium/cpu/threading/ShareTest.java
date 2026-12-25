package dev.nitrogenium.cpu.threading;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ShareTest {
	private static void run(Share s, int quarters, double speed, boolean behind, boolean late, boolean makes, int builds, boolean own) {
		for (int i = 0; i < quarters; i++) s.next(false, speed, behind, late, false, makes, builds, own);
	}

	@Test
	void phone() {
		Share s = new Share(8, 4, true);
		s.next(true, 0, false, false, false, true, 0, true);
		assertEquals(7, s.making);
		run(s, 40, 0, false, false, false, 0, true);
		assertEquals(Share.Mode.CALM, s.mode());
		assertEquals(3, s.building);
		run(s, 4, 25, false, false, true, 40, true);
		assertEquals(Share.Mode.RUSH, s.mode());
		assertEquals(6, s.making);
		assertEquals(2, s.building);
		// a pause of a second in the work changes nothing
		run(s, 4, 25, false, false, false, 40, true);
		assertEquals(6, s.making);
		assertEquals(2, s.building);
		// frames suffer: not more than usual any longer, but not less either
		run(s, 10, 25, false, true, true, 40, true);
		assertEquals(4, s.making);
		run(s, 9, 0, false, false, true, 40, true);
		assertEquals(Share.Mode.WALK, s.mode());
	}

	@Test
	void server() {
		Share s = new Share(16, 13, false);
		run(s, 10, 25, false, false, true, 300, false);
		assertTrue(s.building >= 13 && s.building <= 15);
		assertTrue(s.making >= 1 && s.making < s.building);
	}

	@Test
	void small() {
		for (int cores = 1; cores <= 4; cores++) {
			Share s = new Share(cores, 1, true);
			for (double v : new double[]{0, 6, 30}) {
				run(s, 30, v, false, false, true, 500, true);
				assertTrue(s.making >= 1 && s.building >= 1);
			}
		}
	}

	@Test
	void crewObeysWhileBusyAndHelpsInAJam() throws Exception {
		ForkJoinPool pool = new ForkJoinPool(4);
		try {
			Crew crew = Crew.of(pool);
			crew.limit(1);
			long end = System.nanoTime() + 5_000_000_000L;
			while (crew.resting() < 3 && System.nanoTime() < end) Thread.sleep(10);
			assertEquals(3, crew.resting());
			AtomicInteger now = new AtomicInteger(), most = new AtomicInteger();
			CountDownLatch all = new CountDownLatch(60);
			for (int i = 0; i < 60; i++) {
				pool.execute(() -> {
					most.accumulateAndGet(now.incrementAndGet(), Math::max);
					long until = System.nanoTime() + 2_000_000L;
					while (System.nanoTime() < until) Thread.onSpinWait();
					now.decrementAndGet();
					all.countDown();
				});
			}
			assertTrue(all.await(10, TimeUnit.SECONDS));
			assertEquals(1, most.get());
			CountDownLatch jam = new CountDownLatch(1);
			pool.execute(() -> {
				CountDownLatch inner = new CountDownLatch(1);
				pool.execute(inner::countDown);
				try {
					inner.await();
				} catch (InterruptedException e) {
					return;
				}
				jam.countDown();
			});
			assertTrue(jam.await(10, TimeUnit.SECONDS));
		} finally {
			pool.shutdownNow();
		}
	}
}
