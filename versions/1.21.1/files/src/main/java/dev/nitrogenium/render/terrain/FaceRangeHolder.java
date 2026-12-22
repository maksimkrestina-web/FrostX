package dev.nitrogenium.render.terrain;

/** Implemented on {@code BuiltBuffer} by mixin: carries face ranges from the build worker to the upload. */
public interface FaceRangeHolder {
	FaceRanges nitrogenium$getFaceRanges();

	void nitrogenium$setFaceRanges(FaceRanges ranges);

	/** Animated-sprite mask of the mesh (see AnimationVisibility; 0 = unknown). */
	int nitrogenium$getAnimMask();

	void nitrogenium$setAnimMask(int mask);

	/** Section position (SectionPos.asLong) the mesh was moved to region space for; valid if {@link #nitrogenium$isRegionShifted()}. */
	long nitrogenium$getRegionSection();

	/** Whether the vertex positions are relative to the region instead of the section (see RegionRenderer). */
	boolean nitrogenium$isRegionShifted();

	/** Index of the arena layer (solid, cutout mipped, cutout). */
	int nitrogenium$getArenaLayer();

	void nitrogenium$setRegionShifted(boolean shifted, long section, int layer);
}
