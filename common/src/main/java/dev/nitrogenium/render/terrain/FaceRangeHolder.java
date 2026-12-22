package dev.nitrogenium.render.terrain;

/** Implemented on {@code BuiltBuffer} by mixin: carries face ranges from the build worker to the upload. */
public interface FaceRangeHolder {
	FaceRanges nitrogenium$getFaceRanges();

	void nitrogenium$setFaceRanges(FaceRanges ranges);

	/** True when vertex positions were moved from section-relative to region-relative. */
	boolean nitrogenium$isRegionShifted();

	void nitrogenium$setRegionShifted(boolean shifted);

	/** Animated-sprite mask of the mesh (see AnimationVisibility; 0 = unknown). */
	int nitrogenium$getAnimMask();

	void nitrogenium$setAnimMask(int mask);
}
