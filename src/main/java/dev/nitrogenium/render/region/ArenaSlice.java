package dev.nitrogenium.render.region;

import dev.nitrogenium.render.terrain.FaceRanges;
import org.jetbrains.annotations.Nullable;

/**
 * One section layer's geometry inside a {@link RegionArena}. It hangs on vanilla's per-layer draw record
 * ({@link ArenaHolder}) and is closed together with the section's mesh.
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
	/** Animated sprites in this layer (see AnimationVisibility). */
	int animMask;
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
