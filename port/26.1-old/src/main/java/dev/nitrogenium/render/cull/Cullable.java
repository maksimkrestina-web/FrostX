package dev.nitrogenium.render.cull;

/** Implemented on entities and block entities: last result of the occlusion test. */
public interface Cullable {
	/** Last result, whatever its age. */
	boolean nitrogenium$isOccluded();

	/** Clears the result (drawn until the next test). */
	void nitrogenium$setOccluded(boolean occluded);

	/**
	 * Worker thread: stores a result together with the test wave it belongs to, in one volatile
	 * write, so the render thread never sees a result paired with another wave.
	 */
	void nitrogenium$setResult(boolean occluded, int wave);

	/** Result packed as {@code wave << 1 | occluded}; -2 when never tested. */
	int nitrogenium$result();

	/**
	 * Render thread: whether this object has to be tested again. True when a new test wave started
	 * ({@code wave} differs from the one it was last submitted in) or it moved more than a quarter
	 * block since; the wave and position are recorded when true is returned.
	 */
	boolean nitrogenium$needsTest(int wave, double x, double y, double z);

	/** Block entities: hidden by the distance limit last frame (hysteresis). */
	boolean nitrogenium$distanceHidden();

	void nitrogenium$setDistanceHidden(boolean hidden);
}
