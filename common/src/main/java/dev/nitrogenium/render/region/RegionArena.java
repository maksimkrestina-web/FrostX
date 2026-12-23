package dev.nitrogenium.render.region;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.governor.FrameSections;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;

/**
 * Shared vertex buffer for one block layer of one region. Section meshes are sub-allocated; when
 * nothing fits, the arena is rebuilt into a larger buffer with the sections packed in spatial order,
 * which keeps neighbouring sections adjacent so their draws merge.
 * <p>
 * Placement, in this order: the section's own previous place (a rebuilt section that did not grow
 * stays where it was, next to its neighbours), the gap right after its spatial predecessor, then the
 * smallest gap that fits (best fit: large gaps stay usable, fewer repacks).
 * <p>
 * Freed space is "stale" until it has been overwritten with zeros ({@link #zeroStale}): a zeroed quad
 * has all four corners at the same point and draws nothing, so draws may run straight through such
 * holes ({@link #gapIsEmpty}) instead of being split at every freed range.
 */
final class RegionArena {
	private static final int MIN_CAPACITY_QUADS = 2048;
	private static final int USAGE = GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC;
	private static final Comparator<ArenaSlice> BY_OFFSET = Comparator.comparingInt(s -> s.offset);
	private static final Comparator<ArenaSlice> BY_LOCAL = Comparator.comparingInt(s -> s.localIndex);

	final Region region;
	final int layerIndex;
	final int quadBytes;
	final int vertexStride;
	/** Byte offsets of position and texture coordinates in a vertex (-1 if missing), for the shadow pass. */
	int positionOffset = 0, uvOffset = -1;
	@Nullable
	GpuBuffer buffer;
	int capacity;
	int used;
	boolean pendingMaintenance;
	/** Queued for zeroing (see {@link RegionRenderer}). */
	boolean pendingZero;
	/** Live slices sorted by offset. */
	final ArrayList<ArenaSlice> live = new ArrayList<>();
	/** Visible ranges of this arena for the current frame. */
	final Region.DrawList draws = new Region.DrawList();

	/** Freed ranges not zeroed yet (quads). */
	private final RangeSet stale = new RangeSet();

	RegionArena(Region region, int layerIndex, int vertexStride) {
		this.region = region;
		this.layerIndex = layerIndex;
		this.quadBytes = vertexStride * 4;
		this.vertexStride = vertexStride;
	}

	/**
	 * Places a section mesh. {@code hint} is the offset the section had before this rebuild (or -1);
	 * the section stays there when it still fits.
	 */
	ArenaSlice allocate(long sectionPos, int localIndex, int quads, @Nullable FaceRanges ranges, int hint) {
		int offset = findPlace(localIndex, quads, hint);
		if (offset < 0) {
			timedRepack(quads);
			offset = live.isEmpty() ? 0 : end(live.get(live.size() - 1));
		}
		ArenaSlice slice = new ArenaSlice(this, sectionPos, localIndex, offset, quads, ranges);
		live.add(insertionIndex(offset), slice);
		used += quads;
		stale.remove(offset, offset + quads);
		return slice;
	}

	void write(ArenaSlice slice, ByteBuffer data) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.writeToBuffer(buffer.slice((long) slice.offset * quadBytes, (long) slice.quads * quadBytes), data);
	}

	/** Frees the slice's space (stale until zeroed). Releasing or shrinking the buffer is left to {@link #maintain()}. */
	void free(ArenaSlice slice) {
		if (!live.remove(slice)) return;
		used -= slice.quads;
		if (buffer != null) stale.add(slice.offset, slice.offset + slice.quads);
	}

	/**
	 * Once per frame for arenas that lost sections: release an empty buffer, or shrink one that is
	 * mostly empty. Deferred so a section that is rebuilt (freed, then allocated again in the same
	 * upload) does not recreate the buffer. Returns true when the arena is gone.
	 */
	boolean maintain() {
		if (live.isEmpty()) {
			close();
			return true;
		}
		if (capacity > MIN_CAPACITY_QUADS * 4 && used * 4L < capacity) {
			timedRepack(0);
		}
		return false;
	}

	/** Frees the GPU buffer (arena emptied, replaced or the world was left). */
	void close() {
		if (buffer != null) buffer.close();
		buffer = null;
		capacity = 0;
		used = 0;
		stale.clear();
	}

	long bytes() {
		return (long) capacity * quadBytes;
	}

	boolean hasStale() {
		return !stale.isEmpty();
	}

	/**
	 * Overwrites stale ranges with zeros, at most {@code maxBytes}. Returns the bytes written.
	 * {@code zeros} is a direct buffer of zeros of any size; it is written in chunks of that size.
	 */
	long zeroStale(ByteBuffer zeros, long maxBytes) {
		if (buffer == null) {
			stale.clear();
			return 0;
		}
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		long written = 0;
		int chunkQuads = Math.max(1, zeros.capacity() / quadBytes);
		while (!stale.isEmpty() && written < maxBytes) {
			int i = stale.size() - 1; // from the end: shortening the last range needs no shifting
			int s = stale.start(i), e = stale.end(i);
			int n = Math.min(e - s, chunkQuads);
			ByteBuffer src = zeros.duplicate();
			src.clear().limit(n * quadBytes);
			encoder.writeToBuffer(buffer.slice((long) (e - n) * quadBytes, (long) n * quadBytes), src);
			written += (long) n * quadBytes;
			stale.trimLast(e - n);
		}
		return written;
	}

	/**
	 * Whether a draw may run straight across [{@code from}, {@code to}): no live section in it (it
	 * would be drawn without being visible) and no stale data (it would show old geometry).
	 */
	boolean gapIsEmpty(int from, int to) {
		if (from >= to) return from == to;
		if (!gapIsClean(from, to)) return false;
		int i = insertionIndex(from);
		return i >= live.size() || live.get(i).offset >= to;
	}

	/** No stale range overlaps [{@code from}, {@code to}) (live sections inside are allowed). */
	boolean gapIsClean(int from, int to) {
		return !stale.intersects(from, to);
	}

	/** Free holes between live sections (a measure of fragmentation). */
	int holes() {
		int holes = 0, cursor = 0;
		for (int i = 0, n = live.size(); i < n; i++) {
			ArenaSlice s = live.get(i);
			if (s.offset > cursor) holes++;
			cursor = end(s);
		}
		return holes;
	}

	// ------------------------------------------------------------------ placement

	private int findPlace(int localIndex, int quads, int hint) {
		if (buffer == null) return -1;
		// 1. where it was
		if (hint >= 0 && gapAt(hint) >= quads) return hint;
		// 2. right after the live section that precedes it in space (keeps the buffer in spatial order)
		int pred = -1, predLocal = Integer.MIN_VALUE;
		for (int i = 0, n = live.size(); i < n; i++) {
			int l = live.get(i).localIndex;
			if (l < localIndex && l > predLocal) {
				predLocal = l;
				pred = i;
			}
		}
		if (pred >= 0) {
			int at = end(live.get(pred));
			if (gapAt(at) >= quads) return at;
		}
		// 3. best fit
		int best = -1, bestSize = Integer.MAX_VALUE, cursor = 0;
		for (int i = 0, n = live.size(); i <= n; i++) {
			int next = i < n ? live.get(i).offset : capacity;
			int gap = next - cursor;
			if (gap >= quads && gap < bestSize) {
				best = cursor;
				bestSize = gap;
				if (gap == quads) break;
			}
			if (i < n) cursor = end(live.get(i));
		}
		return best;
	}

	/** Free quads starting exactly at {@code at} (0 if a live section starts or covers it). */
	private int gapAt(int at) {
		if (at < 0 || at >= capacity) return 0;
		int i = insertionIndex(at);
		if (i > 0 && end(live.get(i - 1)) > at) return 0;
		int next = i < live.size() ? live.get(i).offset : capacity;
		return Math.max(0, next - at);
	}

	/** Index of the first live slice whose offset is >= {@code offset} (binary search). */
	private int insertionIndex(int offset) {
		int lo = 0, hi = live.size();
		while (lo < hi) {
			int mid = (lo + hi) >>> 1;
			if (live.get(mid).offset < offset) lo = mid + 1;
			else hi = mid;
		}
		return lo;
	}

	private static int end(ArenaSlice s) {
		return s.offset + s.quads;
	}

	// ------------------------------------------------------------------ repack

	private void timedRepack(int extra) {
		FrameSections.enter("nitrogenium:repack");
		try {
			repack(extra);
		} finally {
			FrameSections.leave();
		}
	}

	/** Rebuilds into a buffer with room for {@code extra} more quads, sections packed in spatial order. */
	private void repack(int extra) {
		int needed = used + extra;
		// mostly full: double (few repacks while a region streams in); fragmented: compact with 50 % headroom
		long target = used > capacity * 3L / 4 ? Math.max((long) capacity * 2, (long) needed * 3 / 2) : (long) needed * 3 / 2;
		int newCapacity = (int) Math.max(MIN_CAPACITY_QUADS, Math.min(Integer.MAX_VALUE / 4, target));
		GpuBuffer fresh = RenderSystem.getDevice().createBuffer(
				() -> "Nitrogenium region " + region.rx + "," + region.ry + "," + region.rz + " layer " + layerIndex,
				USAGE, (long) newCapacity * quadBytes);
		GpuBuffer old = buffer;
		if (old != null && !live.isEmpty()) {
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			live.sort(BY_LOCAL);
			int cursor = 0;
			// neighbours in the old buffer that stay neighbours are copied in one go
			int i = 0, n = live.size();
			while (i < n) {
				ArenaSlice first = live.get(i);
				int srcStart = first.offset, dstStart = cursor, len = 0;
				int j = i;
				while (j < n && live.get(j).offset == srcStart + len) {
					ArenaSlice s = live.get(j);
					s.offset = cursor;
					cursor += s.quads;
					len += s.quads;
					j++;
				}
				encoder.copyToBuffer(old.slice((long) srcStart * quadBytes, (long) len * quadBytes),
						fresh.slice((long) dstStart * quadBytes, (long) len * quadBytes));
				i = j;
			}
			live.sort(BY_OFFSET);
		}
		if (old != null) old.close();
		buffer = fresh;
		capacity = newCapacity;
		// everything is packed from 0: no holes, nothing stale (the tail after the last section is never drawn)
		stale.clear();
		RegionRenderer.repacks++;
	}
}
