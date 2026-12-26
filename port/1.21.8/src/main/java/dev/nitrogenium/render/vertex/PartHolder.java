package dev.nitrogenium.render.vertex;

/** A part of a model that remembers its boxes and what hangs on it. */
public interface PartHolder {
	/** Whether this part and all below it are of the game's own making, so that they can be written as a whole. */
	boolean nitrogenium$plain();

	Shape[] nitrogenium$shapes();

	PartHolder[] nitrogenium$children();

	/** How many levels hang below this one. */
	int nitrogenium$depth();
}
