package dev.nitrogenium.render.terrain;

/** Implemented by BufferBuilder through a mixin. */
public interface MaterialTagged {
	void nitrogenium$setMaterial(int tag, float baseY);

	/** Colored block light code for the block being meshed (0 = none). */
	void nitrogenium$setLightCode(int code);
}
