package dev.nitrogenium.render.terrain;

import dev.nitrogenium.config.NitrogeniumConfig;

import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Experimental (off by default): reuses the {@code long[]} arrays of the block-state copies that
 * vanilla makes on the render thread for every section it schedules for meshing (the snapshot each
 * {@code RenderedChunk} holds). In our profile those copies were the second largest allocation of
 * the render thread while chunks stream in.
 * <p>
 * Lifetime: a snapshot belongs to the per-frame region builder of {@code updateChunks} (one
 * reference) and to every region built from it (one reference each). The builder's reference is
 * dropped when {@code updateChunks} returns, a region's when its section build returns. Only when
 * the count reaches zero do the arrays go back to the pool; a region whose build never runs
 * (cancelled) simply keeps them, and they are garbage-collected as before.
 */
public final class SnapshotPool {
	/** Implemented on RenderedChunk by mixin. */
	public interface Snapshot {
		AtomicInteger nitrogenium$refs();

		long[][] nitrogenium$arrays();

		void nitrogenium$setArrays(long[][] arrays);
	}

	/** Implemented on ChunkRendererRegion by mixin. */
	public interface RegionSnapshots {
		Object[] nitrogenium$snapshots();

		/** True exactly once, for the first caller after the region counted its references. */
		boolean nitrogenium$takeRelease();
	}

	private static final int MAX_LENGTH = 4096;
	private static final int PER_LENGTH = 96;
	/**
	 * Holders for a snapshot's array list, reused like the arrays: one chunk column copies about 25 to
	 * 50 containers, so a holder of {@link #HOLDER_LENGTH} fits all but the tallest worlds (those get an
	 * exact array). Unused slots are null; {@link #drop} skips them.
	 */
	private static final int HOLDER_LENGTH = 64;
	private static final ArrayBlockingQueue<long[][]> HOLDERS = new ArrayBlockingQueue<>(256);
	@SuppressWarnings("unchecked")
	private static final ArrayBlockingQueue<long[]>[] POOL = new ArrayBlockingQueue[MAX_LENGTH + 1];

	// render thread
	private static boolean frameActive;
	private static volatile boolean capturing;
	private static Thread renderThread;
	private static long[][] pending = new long[8][];
	private static int pendingCount;
	private static final ArrayList<Snapshot> FRAME = new ArrayList<>();

	private SnapshotPool() {
	}

	/** Start of WorldRenderer#updateChunks. */
	public static void beginFrame(boolean ownTerrain) {
		beginFrame(ownTerrain, NitrogeniumConfig.get().pooledChunkSnapshots);
	}

	static void beginFrame(boolean ownTerrain, boolean enabled) {
		frameActive = ownTerrain && enabled;
		renderThread = Thread.currentThread();
	}

	/** End of WorldRenderer#updateChunks: the builder's references go away. */
	public static void endFrame() {
		frameActive = false;
		capturing = false;
		for (int i = 0, n = FRAME.size(); i < n; i++) drop(FRAME.get(i));
		FRAME.clear();
	}

	/** Around ChunkRendererRegionBuilder#getRenderedChunk (render thread). */
	public static void beginSnapshot() {
		if (!frameActive) return;
		capturing = true;
		pendingCount = 0;
	}

	public static void endSnapshot(Object renderedChunk) {
		if (!capturing) return;
		capturing = false;
		if (pendingCount == 0 || !(renderedChunk instanceof Snapshot s) || s.nitrogenium$arrays() != null) {
			pendingCount = 0; // cached snapshot or nothing copied
			return;
		}
		long[][] arrays = pendingCount <= HOLDER_LENGTH ? HOLDERS.poll() : null;
		if (arrays == null) arrays = new long[Math.max(pendingCount, pendingCount <= HOLDER_LENGTH ? HOLDER_LENGTH : 0)][];
		System.arraycopy(pending, 0, arrays, 0, pendingCount);
		java.util.Arrays.fill(pending, 0, pendingCount, null);
		pendingCount = 0;
		s.nitrogenium$setArrays(arrays);
		s.nitrogenium$refs().set(1); // the builder's reference
		FRAME.add(s);
	}

	/** Called from PackedIntegerArray#copy: a pooled copy of {@code data}, or null to copy normally. */
	public static long[] copyIfCapturing(long[] data) {
		// other threads (integrated server, chunk saving) copy containers too: never theirs
		if (!capturing || Thread.currentThread() != renderThread || data.length == 0 || data.length > MAX_LENGTH) return null;
		long[] copy = take(data.length);
		System.arraycopy(data, 0, copy, 0, data.length);
		if (pendingCount == pending.length) pending = java.util.Arrays.copyOf(pending, pendingCount * 2);
		pending[pendingCount++] = copy;
		return copy;
	}

	/** End of ChunkRendererRegion's constructor: one reference per snapshot it reads. */
	public static void retain(Object[] snapshots) {
		for (Object o : snapshots) {
			if (o instanceof Snapshot s && s.nitrogenium$arrays() != null) s.nitrogenium$refs().incrementAndGet();
		}
	}

	/** End of SectionBuilder#build (worker or render thread). */
	public static void releaseRegion(Object region) {
		if (!(region instanceof RegionSnapshots r) || !r.nitrogenium$takeRelease()) return;
		for (Object o : r.nitrogenium$snapshots()) {
			if (o instanceof Snapshot s && s.nitrogenium$arrays() != null) drop(s);
		}
	}

	private static void drop(Snapshot s) {
		if (s.nitrogenium$refs().decrementAndGet() != 0) return;
		long[][] arrays = s.nitrogenium$arrays();
		s.nitrogenium$setArrays(null);
		if (arrays == null) return;
		for (long[] a : arrays) give(a);
		if (arrays.length == HOLDER_LENGTH) {
			java.util.Arrays.fill(arrays, null);
			HOLDERS.offer(arrays); // full: let the GC have it
		}
	}

	/**
	 * Leaving the world: the pooled arrays (up to {@code PER_LENGTH} per length, several MB in the
	 * old generation) are of no use until the next world streams in, so let the GC have them.
	 * Snapshots still referenced by running builds return their arrays to the empty queues later.
	 */
	public static void clearPool() {
		for (ArrayBlockingQueue<long[]> q : POOL) {
			if (q != null) q.clear();
		}
		HOLDERS.clear();
	}

	private static long[] take(int length) {
		ArrayBlockingQueue<long[]> q = POOL[length];
		long[] a = q == null ? null : q.poll();
		return a != null ? a : new long[length];
	}

	private static void give(long[] a) {
		if (a == null || a.length > MAX_LENGTH) return;
		ArrayBlockingQueue<long[]> q = POOL[a.length];
		if (q == null) {
			synchronized (POOL) {
				q = POOL[a.length];
				if (q == null) POOL[a.length] = q = new ArrayBlockingQueue<>(PER_LENGTH);
			}
		}
		q.offer(a); // full: let the GC have it
	}
}
