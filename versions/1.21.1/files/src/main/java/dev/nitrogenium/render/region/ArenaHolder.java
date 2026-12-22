package dev.nitrogenium.render.region;

import org.jetbrains.annotations.Nullable;

/** Implemented by mixin on {@code VertexBuffer}: where the geometry of this section layer lies in a region arena. */
public interface ArenaHolder {
	@Nullable
	ArenaSlice nitrogenium$getSlice();

	/** Closes the slice, if there is one (the buffer holds nothing any more). */
	void nitrogenium$dropSlice();
}
