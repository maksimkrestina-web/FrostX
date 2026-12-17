package dev.frostx.render.cull;

/** Implemented on entities and block entities: last result of the occlusion test. */
public interface Cullable {
	boolean frostx$isOccluded();

	void frostx$setOccluded(boolean occluded);
}
