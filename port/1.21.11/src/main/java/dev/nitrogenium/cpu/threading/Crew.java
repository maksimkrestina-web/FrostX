package dev.nitrogenium.cpu.threading;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Lets only some of the threads of the game's pool work, and changes how many while they are busy. A pool can be told to be
 * smaller, but it obeys only when it runs out of work, which it never does while the world is being made. So the threads that
 * should rest are given something to do: to wait.
 * <p>
 * A task may wait for others of the same pool. Should all threads that are left wait like this, nothing would ever move again;
 * so those that rest look up now and then, and if there is work and nobody is at it, they help.
 */
final class Crew {
	private static final long LOOK = 100, HELP = 3_000;

	private final ForkJoinPool pool;
	private final int size;
	private final ReentrantLock lock = new ReentrantLock();
	private final Condition change = lock.newCondition();
	/** Threads that should rest, rest, and have been asked to; until when everybody works. */
	private int wanted, resting, asked;
	private long help;
	private long stuckSince = System.currentTimeMillis();

	private Crew(ForkJoinPool pool) {
		this.pool = pool;
		size = pool.getParallelism();
	}

	/** Null if it is a pool of another kind or has one thread only. */
	static Crew of(ExecutorService service) {
		return service instanceof ForkJoinPool p && p.getParallelism() > 1 && !p.isShutdown() ? new Crew(p) : null;
	}

	int size() {
		return size;
	}

	/** Threads that may work. */
	int limit() {
		lock.lock();
		try {
			return size - wanted;
		} finally {
			lock.unlock();
		}
	}

	/** Those that really rest at the moment. */
	int resting() {
		lock.lock();
		try {
			return resting;
		} finally {
			lock.unlock();
		}
	}

	boolean busy() {
		return pool.hasQueuedSubmissions() || pool.getQueuedTaskCount() > 0 || pool.getActiveThreadCount() > resting();
	}

	/** From now on at most that many work. */
	void limit(int threads) {
		int more;
		lock.lock();
		try {
			int now = Math.max(0, Math.min(size - 1, size - threads));
			if (now != wanted) {
				wanted = now;
				change.signalAll();
			}
			more = help(System.currentTimeMillis()) ? 0 : wanted - asked;
			asked += Math.max(0, more);
		} finally {
			lock.unlock();
		}
		for (int i = 0; i < more; i++) {
			try {
				pool.execute(this::rest);
			} catch (RuntimeException e) { // the pool is closing
				lock.lock();
				asked--;
				lock.unlock();
			}
		}
	}

	private boolean help(long now) {
		return now < help;
	}

	private void rest() {
		lock.lock();
		try {
			if (resting++ == 0) stuckSince = System.currentTimeMillis();
			try {
				while (asked <= wanted && !pool.isShutdown()) {
					change.await(LOOK, TimeUnit.MILLISECONDS);
					long now = System.currentTimeMillis();
					if (help(now)) return;
					if (stuck(now)) {
						help = now + HELP;
						change.signalAll();
						return;
					}
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				resting--;
				asked--;
			}
		} finally {
			lock.unlock();
		}
	}

	/** There is work, but all that should do it have been waiting for something for a while. */
	private boolean stuck(long now) {
		boolean work = pool.hasQueuedSubmissions() || pool.getQueuedTaskCount() > 0;
		if (!work || pool.getRunningThreadCount() > 1) stuckSince = now; // the one that asks is running itself
		return now - stuckSince > 2 * LOOK;
	}
}
