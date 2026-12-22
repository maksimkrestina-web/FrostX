package dev.nitrogenium.render.anim;

/** Implemented on {@code SpriteContents.Animator} by mixin: which {@link AnimatedTextures} category it animates. */
public interface AnimatorCategory {
	byte nitrogenium$category();

	void nitrogenium$setCategory(byte category);

	/** {@link AnimationVisibility} bit of the sprite, -1 when it is not tracked. */
	byte nitrogenium$visibilityBit();

	void nitrogenium$setVisibilityBit(byte bit);
}
