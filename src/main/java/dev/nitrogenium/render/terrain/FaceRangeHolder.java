package dev.nitrogenium.render.terrain;

/** Implemented by mixin on the finished mesh and on vanilla's per-layer draw record: what the draw list needs to know about a section layer. */
public interface FaceRangeHolder {
	/** Null when the layer is not grouped by facing direction. */
	FaceRanges nitrogenium$getFaceRanges();

	void nitrogenium$setFaceRanges(FaceRanges ranges);

	/** Animated-sprite mask of the mesh (see AnimationVisibility; 0 = unknown). */
	int nitrogenium$getAnimMask();

	void nitrogenium$setAnimMask(int mask);

	/** Whether the vertex positions are relative to the region instead of the section (see RegionRenderer). */
	boolean nitrogenium$isRegionShifted();

	void nitrogenium$setRegionShifted(boolean shifted);
}
