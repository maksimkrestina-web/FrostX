package dev.nitrogenium.engine;

/** The game, as the engine sees it. */
public interface Host {
	/** Main thread. Whether the column and the eight around it have arrived, with their light. */
	boolean ready(int x, int z);

	/** Main thread. Whether a section holds nothing but air: it gets no mesh then. */
	boolean empty(int x, int y, int z);

	/** Main thread. What a worker needs to make the mesh of a section and could not read safely itself. */
	Object prepare(int x, int y, int z);

	/** One for each worker thread, made and used on it. */
	Worker worker();

	/** Main thread. A mesh was installed (or a section emptied: {@code payload} null). */
	void installed(int slot, Object payload);

	/** Main thread. The mesh of a section is in place; {@code started}: when a worker began with it ({@link System#nanoTime}). */
	default void shown(int x, int y, int z, long started) {
	}

	interface Worker {
		/** Fills the mesh: {@link Mesh#links}, {@link Mesh#payload}, and the layers through a {@link Packer}. */
		void build(Mesh mesh, Object prepared, Camera camera) throws Exception;

		/** The thread ends: gives back the memory it worked in. */
		default void close() {
		}
	}

	/** Where the camera was when the frame began. */
	record Camera(double x, double y, double z) {
	}
}
