package dev.nitrogenium.render.cull;

/** Implemented on entities and block entities: last result of the occlusion test. */
public interface Cullable {
	boolean nitrogenium$isOccluded();

	void nitrogenium$setOccluded(boolean occluded);
}
