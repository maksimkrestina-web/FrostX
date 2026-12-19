package dev.nitrogenium.render.cull;

/** Implemented on entities and block entities: last result of the occlusion test. */
public interface Cullable {
	boolean nitrogenium$isOccluded();

	void nitrogenium$setOccluded(boolean occluded);

	/**
	 * Render thread: whether this object has to be tested again. True when a new test wave started
	 * ({@code wave} differs from the one it was last submitted in) or it moved more than a quarter
	 * block since; the wave and position are recorded when true is returned.
	 */
	boolean nitrogenium$needsTest(int wave, double x, double y, double z);
}
