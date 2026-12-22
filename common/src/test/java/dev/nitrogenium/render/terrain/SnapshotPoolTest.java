package dev.nitrogenium.render.terrain;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class SnapshotPoolTest {
	static final class FakeSnapshot implements SnapshotPool.Snapshot {
		final AtomicInteger refs = new AtomicInteger();
		long[][] arrays;

		public AtomicInteger nitrogenium$refs() {
			return refs;
		}

		public long[][] nitrogenium$arrays() {
			return arrays;
		}

		public void nitrogenium$setArrays(long[][] a) {
			arrays = a;
		}
	}

	static final class FakeRegion implements SnapshotPool.RegionSnapshots {
		final Object[] snapshots;
		final AtomicBoolean counted = new AtomicBoolean();

		FakeRegion(Object... snapshots) {
			this.snapshots = snapshots;
			SnapshotPool.retain(snapshots);
			counted.set(true);
		}

		public Object[] nitrogenium$snapshots() {
			return snapshots;
		}

		public boolean nitrogenium$takeRelease() {
			return counted.compareAndSet(true, false);
		}
	}

	private static long[] snapshot(FakeSnapshot s, long[] data) {
		SnapshotPool.beginSnapshot();
		long[] copy = SnapshotPool.copyIfCapturing(data);
		SnapshotPool.endSnapshot(s);
		return copy;
	}

	@Test
	void arraysReturnOnlyAfterBuilderAndEveryRegion() {
		long[] data = {1, 2, 3, 4, 5};
		SnapshotPool.beginFrame(true, true);
		FakeSnapshot a = new FakeSnapshot();
		long[] copy = snapshot(a, data);
		assertNotNull(copy);
		assertNotSame(data, copy);
		assertArrayEquals(data, copy);
		assertEquals(1, a.refs.get());

		FakeRegion r1 = new FakeRegion(a);
		FakeRegion r2 = new FakeRegion(a);
		assertEquals(3, a.refs.get());

		// a region finishing while the frame still builds regions must not free the copy
		SnapshotPool.releaseRegion(r1);
		SnapshotPool.releaseRegion(r1); // second call is a no-op
		assertEquals(2, a.refs.get());
		SnapshotPool.endFrame();
		assertEquals(1, a.refs.get());
		assertNotNull(a.arrays);

		SnapshotPool.releaseRegion(r2);
		assertEquals(0, a.refs.get());
		assertNull(a.arrays);

		// the freed array is handed out again
		SnapshotPool.beginFrame(true, true);
		long[] again = snapshot(new FakeSnapshot(), new long[]{9, 9, 9, 9, 9});
		assertSame(copy, again);
		assertArrayEquals(new long[]{9, 9, 9, 9, 9}, again);
		SnapshotPool.endFrame();
	}

	@Test
	void disabledOrOtherThreadsCopyNormally() throws Exception {
		SnapshotPool.beginFrame(true, false);
		SnapshotPool.beginSnapshot();
		assertNull(SnapshotPool.copyIfCapturing(new long[]{1}));
		SnapshotPool.endFrame();

		SnapshotPool.beginFrame(true, true);
		SnapshotPool.beginSnapshot();
		long[][] fromOther = new long[1][];
		Thread t = new Thread(() -> fromOther[0] = SnapshotPool.copyIfCapturing(new long[]{1}));
		t.start();
		t.join();
		assertNull(fromOther[0]);
		SnapshotPool.endSnapshot(new FakeSnapshot());
		SnapshotPool.endFrame();
	}
}
