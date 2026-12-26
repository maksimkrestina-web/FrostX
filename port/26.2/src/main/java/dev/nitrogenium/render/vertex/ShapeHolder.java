package dev.nitrogenium.render.vertex;

/** A box of a model that remembers how it is written. */
public interface ShapeHolder {
	/** Null if the game has to write it. */
	Shape nitrogenium$shape();
}
