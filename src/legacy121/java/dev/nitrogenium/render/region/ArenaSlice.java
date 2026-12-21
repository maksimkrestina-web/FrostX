package dev.nitrogenium.render.region;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.jetbrains.annotations.Nullable;

/**
 * One section layer's geometry inside a {@link RegionArena}. It stands in for the section's own
 * vertex buffer in vanilla's {@code Buffers}, so vanilla's lifecycle (re-upload, section unload,
 * world change) frees the arena space through {@link #close()}.
 */
public final class ArenaSlice extends GpuBuffer {
	final RegionArena arena;
	final long sectionPos;
	/** Local section index inside the region, used to keep neighbours adjacent when repacking. */
	final int localIndex;
	final int quads;
	@Nullable
	final FaceRanges ranges;
	/** Offset in quads inside the arena buffer; changes when the arena is repacked. */
	int offset;
	private boolean closed;

	ArenaSlice(RegionArena arena, long sectionPos, int localIndex, int offset, int quads, @Nullable FaceRanges ranges) {
		super(GpuBuffer.USAGE_VERTEX, (long) quads * arena.quadBytes);
		this.arena = arena;
		this.sectionPos = sectionPos;
		this.localIndex = localIndex;
		this.offset = offset;
		this.quads = quads;
		this.ranges = ranges;
	}

	@Override
	public boolean isClosed() {
		return closed;
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		RegionRenderer.release(this);
	}
}
