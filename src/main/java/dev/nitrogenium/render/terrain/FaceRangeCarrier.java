package dev.nitrogenium.render.terrain;

/** Implemented on {@code GpuBuffer} by mixin: the face ranges of the section mesh it holds (render thread only). */
public interface FaceRangeCarrier {
	FaceRanges nitrogenium$getBufferFaceRanges();

	void nitrogenium$setBufferFaceRanges(FaceRanges ranges);
}
