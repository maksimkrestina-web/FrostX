package dev.nitrogenium.render.region;

import dev.nitrogenium.render.terrain.FaceRanges;
import org.jetbrains.annotations.Nullable;

/**
 * One section layer's geometry inside a {@link RegionArena}. It hangs on the section's own
 * {@code VertexBuffer} ({@link ArenaHolder}), which then holds no geometry itself, and is closed with it.
 */
public final class ArenaSlice {
	final RegionArena arena;
	final long sectionPos;
	/** Local section index inside the region, used to keep neighbours adjacent when repacking. */
	final int localIndex;
	final int quads;
	@Nullable
	final FaceRanges ranges;
	/** Offset in quads inside the arena buffer; changes when the arena is repacked. */
	int offset;
	/** Passes in a row in which the section reported this layer as empty. */
	int emptyPasses;
	private boolean closed;

	ArenaSlice(RegionArena arena, long sectionPos, int localIndex, int offset, int quads, @Nullable FaceRanges ranges) {
		this.arena = arena;
		this.sectionPos = sectionPos;
		this.localIndex = localIndex;
		this.offset = offset;
		this.quads = quads;
		this.ranges = ranges;
	}

	public boolean isClosed() {
		return closed;
	}

	public void close() {
		if (closed) return;
		closed = true;
		RegionRenderer.release(this);
	}
}
