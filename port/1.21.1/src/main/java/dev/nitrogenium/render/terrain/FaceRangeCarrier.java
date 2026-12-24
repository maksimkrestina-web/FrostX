package dev.nitrogenium.render.terrain;

/** Implemented on {@code VertexBuffer} by mixin: what is known about the section mesh it holds (render thread only). */
public interface FaceRangeCarrier {
	FaceRanges nitrogenium$getBufferFaceRanges();

	/** Animated-sprite mask of the mesh in this buffer (see AnimationVisibility; 0 = unknown). */
	int nitrogenium$getAnimMask();

	/** Whole mesh drawn through the shared quad index buffer: any quad range can be drawn on its own. */
	boolean nitrogenium$sharedQuadIndices(int quads);

	/** Draws {@code quads} quads starting at {@code firstQuad}; the buffer must be bound. */
	void nitrogenium$drawQuads(int firstQuad, int quads);

	/** The next upload of this buffer skips the frame budget (a block the player changed). */
	void nitrogenium$markUrgent();

	/** True once after {@link #nitrogenium$markUrgent()}. */
	boolean nitrogenium$takeUrgent();
}
