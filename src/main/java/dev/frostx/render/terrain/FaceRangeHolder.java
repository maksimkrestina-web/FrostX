package dev.frostx.render.terrain;

/** Implemented on {@code BuiltBuffer} by mixin: carries face ranges from the build worker to the upload. */
public interface FaceRangeHolder {
	FaceRanges frostx$getFaceRanges();

	void frostx$setFaceRanges(FaceRanges ranges);
}
