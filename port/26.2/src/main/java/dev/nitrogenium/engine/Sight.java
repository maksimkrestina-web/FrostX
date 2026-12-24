package dev.nitrogenium.engine;

import java.util.concurrent.locks.LockSupport;

/**
 * The thread that searches for what can be seen ({@link Occlusion}). It gets one request at a time and answers with a
 * result the main thread picks up when it needs it, usually within the same frame.
 */
final class Sight implements AutoCloseable {
	private final Grid grid;
	private final Occlusion occlusion;
	private final Thread thread;
	private volatile boolean closed;

	/** The request; written by the main thread while {@link #state} is idle. */
	private int x, y, z;
	private boolean open;
	private float blocks;
	private volatile int state;
	private static final int IDLE = 0, ASKED = 1, DONE = 2;
	private Occlusion.Result result, spare;
	private Throwable error;
	private Thread waiting;

	Sight(Grid grid) {
		this.grid = grid;
		occlusion = new Occlusion(grid);
		result = new Occlusion.Result(grid);
		spare = new Occlusion.Result(grid);
		thread = new Thread(this::run, "Nitrogenium sight");
		thread.setDaemon(true);
		thread.setPriority(Thread.NORM_PRIORITY + 1);
		thread.start();
	}

	private void run() {
		while (!closed) {
			if (state != ASKED) {
				LockSupport.park(this);
				continue;
			}
			try {
				occlusion.search(result, x, y, z, open, blocks);
			} catch (Throwable t) {
				error = t;
			}
			state = DONE;
			Thread w = waiting;
			if (w != null) LockSupport.unpark(w);
		}
	}

	/** Searching, or an answer lies ready. */
	boolean busy() {
		return state != IDLE;
	}

	/** Whether {@link #ask} may be called. */
	boolean free() {
		return state == IDLE && result != null;
	}

	/** Only when it is {@link #free}. */
	void ask(int x, int y, int z, boolean open, float blocks) {
		this.x = x;
		this.y = y;
		this.z = z;
		this.open = open;
		this.blocks = blocks;
		state = ASKED;
		LockSupport.unpark(thread);
	}

	/** The result if there is a new one; it belongs to the caller until {@link #back}. Waits for it up to {@code nanos}. */
	Occlusion.Result take(long nanos) {
		if (state == ASKED && nanos > 0) {
			long end = System.nanoTime() + nanos;
			waiting = Thread.currentThread();
			for (int i = 0; state == ASKED; i++) {
				long left = end - System.nanoTime();
				if (left <= 0) break;
				if (i < 200) Thread.onSpinWait();
				else LockSupport.parkNanos(this, Math.min(left, 50_000L));
			}
			waiting = null;
		}
		if (state != DONE) return null;
		if (error != null) throw new IllegalStateException("search failed", error);
		Occlusion.Result r = result;
		result = spare;
		spare = null;
		state = IDLE;
		return r;
	}

	/** A result that is no longer needed. */
	void back(Occlusion.Result r) {
		if (result == null) result = r;
		else spare = r;
	}

	@Override
	public void close() {
		closed = true;
		LockSupport.unpark(thread);
		try {
			thread.join(2000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
