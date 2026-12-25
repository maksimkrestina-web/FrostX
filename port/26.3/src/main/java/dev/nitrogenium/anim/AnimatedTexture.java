package dev.nitrogenium.anim;

/** A texture of an atlas; what is noted here matters only for those that move. */
public interface AnimatedTexture {
	boolean nitrogenium$moves();

	/** Its number for the masks of the sections, see {@link Animations#mask}. */
	int nitrogenium$number();

	void nitrogenium$number(int number);

	/** The client tick in which something other than the terrain was drawn with it. */
	int nitrogenium$used();

	void nitrogenium$used(int tick);

	/** Which switch of the settings it belongs to, and whether it may rest: see {@link Animations#kind}. */
	int nitrogenium$kind();
}
