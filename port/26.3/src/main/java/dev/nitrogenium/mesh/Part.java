package dev.nitrogenium.mesh;

/** A piece of a block's model with all its quads. */
final class Part {
	/** Place of the quads that are drawn whatever is around the block. */
	static final int ALWAYS = 6;

	/** Quads that a neighbour can hide, by the side where it would be; then those that are always drawn. */
	final Side[][] sides;
	/** Its corners are shaded by the blocks around. */
	final boolean smooth;

	Part(Side[][] sides, boolean smooth) {
		this.sides = sides;
		this.smooth = smooth;
	}
}
