package dev.nitrogenium.render.region;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;

/**
 * Shared vertex buffer for one block layer of one region. Section meshes are sub-allocated
 * (first fit); when nothing fits, the arena is rebuilt into a larger buffer with the sections
 * packed in spatial order, which also keeps neighbouring sections adjacent so their draws merge.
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
	/** Live slices sorted by offset. */
	final ArrayList<ArenaSlice> live = new ArrayList<>();

	RegionArena(Region region, int layerIndex, int vertexStride) {
		this.region = region;
		this.layerIndex = layerIndex;
		this.quadBytes = vertexStride * 4;
		this.vertexStride = vertexStride;
	}

	ArenaSlice allocate(long sectionPos, int localIndex, int quads, @Nullable FaceRanges ranges) {
		int offset = findGap(quads);
		if (offset < 0) {
			repack(quads);
			offset = live.isEmpty() ? 0 : end(live.get(live.size() - 1));
		}
		ArenaSlice slice = new ArenaSlice(this, sectionPos, localIndex, offset, quads, ranges);
		int i = 0;
		while (i < live.size() && live.get(i).offset < offset) i++;
		live.add(i, slice);
		used += quads;
		return slice;
	}

	void write(ArenaSlice slice, ByteBuffer data) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.writeToBuffer(buffer.slice((long) slice.offset * quadBytes, (long) slice.quads * quadBytes), data);
	}

	/** Frees the slice's space. Releasing or shrinking the buffer is left to {@link #maintain()}. */
	void free(ArenaSlice slice) {
		if (live.remove(slice)) used -= slice.quads;
	}

	/**
	 * Once per frame for arenas that lost sections: release an empty buffer, or shrink one that is
	 * mostly empty. Deferred so a section that is rebuilt (freed, then allocated again in the same
	 * upload) does not recreate the buffer. Returns true when the arena is gone.
	 */
	boolean maintain() {
		if (live.isEmpty()) {
			if (buffer != null) buffer.close();
			buffer = null;
			capacity = 0;
			used = 0;
			return true;
		}
		if (capacity > MIN_CAPACITY_QUADS * 4 && used * 4L < capacity) {
			repack(0);
		}
		return false;
	}

	long bytes() {
		return (long) capacity * quadBytes;
	}

	private int findGap(int quads) {
		if (buffer == null) return -1;
		int cursor = 0;
		for (ArenaSlice s : live) {
			if (s.offset - cursor >= quads) return cursor;
			cursor = end(s);
		}
		return capacity - cursor >= quads ? cursor : -1;
	}

	private static int end(ArenaSlice s) {
		return s.offset + s.quads;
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
			for (ArenaSlice s : live) {
				encoder.copyToBuffer(old.slice((long) s.offset * quadBytes, (long) s.quads * quadBytes),
						fresh.slice((long) cursor * quadBytes, (long) s.quads * quadBytes));
				s.offset = cursor;
				cursor += s.quads;
			}
			live.sort(BY_OFFSET);
		}
		if (old != null) old.close();
		buffer = fresh;
		capacity = newCapacity;
		RegionRenderer.repacks++;
	}
}
