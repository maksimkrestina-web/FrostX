package dev.nitrogenium.render.region;

import org.jetbrains.annotations.Nullable;

/** Implemented by mixin on vanilla's per-layer draw record of a section: where its geometry lies in a region arena. */
public interface ArenaHolder {
	@Nullable
	ArenaSlice nitrogenium$getSlice();

	void nitrogenium$setSlice(@Nullable ArenaSlice slice);
}
