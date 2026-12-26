package dev.nitrogenium.engine;

import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/** The worker threads that make meshes and sort translucent quads. */
final class Builders implements AutoCloseable {
	/** Translucent quads to be sorted for another place of the camera. */
	static final class Sort {
		int slot, stamp, quads;
		float[] centers;
		float x, y, z;
		long order;
		Object owner;
	}

	private record Job(Mesh mesh, Object prepared, Sort sort) {
	}

	private final Host host;
	private final Thread[] threads;
	private final ReentrantLock lock = new ReentrantLock();
	private final Condition work = lock.newCondition(), rest = lock.newCondition();
	/** The first ones work, the others rest. */
	private volatile int allowed;
	private final ArrayDeque<Job> urgent = new ArrayDeque<>(), normal = new ArrayDeque<>();
	private volatile boolean closed;
	volatile Host.Camera camera = new Host.Camera(0, 0, 0);

	final ConcurrentLinkedQueue<Mesh> done = new ConcurrentLinkedQueue<>(), doneUrgent = new ConcurrentLinkedQueue<>();
	final ConcurrentLinkedQueue<Sort> sorted = new ConcurrentLinkedQueue<>();

	Builders(Host host, int count, int priority) {
		this.host = host;
		threads = new Thread[count];
		allowed = count;
		for (int i = 0; i < count; i++) {
			int number = i;
			Thread t = threads[i] = new Thread(() -> run(number), "Nitrogenium builder " + (i + 1));
			t.setDaemon(true);
			t.setPriority(priority);
			t.start();
		}
	}

	int count() {
		return Math.min(allowed, threads.length);
	}

	/** From now on that many work at the same time, at least one. */
	void limit(int count) {
		int n = Math.max(1, Math.min(threads.length, count));
		if (n == allowed) return;
		lock.lock();
		try {
			allowed = n;
			rest.signalAll();
			work.signalAll(); // those that no longer may go to rest: a call for work must not reach them
		} finally {
			lock.unlock();
		}
	}

	void build(Mesh mesh, Object prepared) {
		add(new Job(mesh, prepared, null), mesh.urgent);
	}

	void sort(Sort s) {
		add(new Job(null, null, s), true);
	}

	private void add(Job j, boolean first) {
		lock.lock();
		try {
			(first ? urgent : normal).add(j);
			work.signal();
		} finally {
			lock.unlock();
		}
	}

	/** Jobs nobody has begun. */
	int waiting() {
		lock.lock();
		try {
			return urgent.size() + normal.size();
		} finally {
			lock.unlock();
		}
	}

	String states() {
		StringBuilder b = new StringBuilder();
		for (Thread t : threads) b.append(t.getState()).append(' ');
		return b.toString().strip();
	}

	private void run(int number) {
		// what a worker needs is not made before it is
		lock.lock();
		try {
			while (number >= allowed && !closed) rest.await();
			if (closed) return;
		} catch (InterruptedException e) {
			return;
		} finally {
			lock.unlock();
		}
		Host.Worker worker = host.worker();
		try {
			serve(number, worker, new Packer());
		} finally {
			worker.close();
		}
	}

	private void serve(int number, Host.Worker worker, Packer packer) {
		while (true) {
			Job j = null;
			lock.lock();
			try {
				while (number >= allowed || (j = urgent.poll()) == null && (j = normal.poll()) == null) {
					if (closed) return;
					(number >= allowed ? rest : work).await();
				}
				if (closed) return;
			} catch (InterruptedException e) {
				return;
			} finally {
				lock.unlock();
			}
			if (j.sort != null) {
				Sort s = j.sort;
				s.order = org.lwjgl.system.MemoryUtil.nmemAllocChecked(s.quads * 24L);
				packer.order(s.centers, s.quads, s.x, s.y, s.z, s.order);
				sorted.add(s);
				continue;
			}
			Mesh m = j.mesh;
			try {
				m.started = System.nanoTime();
				worker.build(m, j.prepared, camera);
			} catch (Throwable t) {
				m.free();
				m.error = t;
			}
			(m.urgent ? doneUrgent : done).add(m);
		}
	}

	@Override
	public void close() {
		closed = true;
		lock.lock();
		try {
			urgent.clear();
			normal.clear();
			work.signalAll();
			rest.signalAll();
		} finally {
			lock.unlock();
		}
		for (Thread t : threads) {
			try {
				t.join(3000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		for (Mesh m; (m = done.poll()) != null; ) m.free();
		for (Mesh m; (m = doneUrgent.poll()) != null; ) m.free();
		for (Sort s; (s = sorted.poll()) != null; ) org.lwjgl.system.MemoryUtil.nmemFree(s.order);
	}
}
