package dev.nitrogenium.terrain;

/** The game's own search for what can be seen, while the engine does that work. */
public interface GameGraph {
	/** Stops, but keeps what it knows about loaded chunks: it is told that only once. */
	void nitrogenium$sleep();
}
