package dev.nitrogenium.engine;

import org.lwjgl.system.MemoryUtil;

/**
 * A section made by a worker, on its way to the GPU: the packed vertices of each layer in native memory, and what one can
 * see through it. The main thread takes it over and frees the memory.
 */
public final class Mesh {
	/** One layer: vertices grouped by side (see {@link Layer}). */
	static final class Part {
		long address, size;
		int quads;
		long low, high;
		/** Sorted layers: where each quad is (x, y, z in the section), or null if their order never matters. */
		float[] centers;
		/** Their first order, as indices; 0 if there is none. */
		long order;
	}

	final int slot, stamp;
	public final int x, y, z;
	/** The section as it was when the work began: it may have changed since. */
	final boolean urgent;
	final Part[] parts;
	/** See {@link Grid#links}. */
	public long links = Grid.OPEN;
	/** Animated textures it shows, one bit each. */
	public long animations;
	/** Whatever the host wants to have back when the section is installed. */
	public Object payload;
	/** Camera when the translucent quads were sorted. */
	float sortX, sortY, sortZ;
	/** When the work began ({@link System#nanoTime}). */
	long started;
	Throwable error;

	Mesh(int slot, int stamp, int x, int y, int z, boolean urgent, int layers) {
		this.slot = slot;
		this.stamp = stamp;
		this.x = x;
		this.y = y;
		this.z = z;
		this.urgent = urgent;
		parts = new Part[layers];
	}

	/** Place of this section in its region, as the vertices carry it. */
	public int local() {
		return slot & 255;
	}

	/** What has to go to the GPU. */
	long bytes() {
		long n = 0;
		for (Part p : parts) if (p != null) n += p.size + (p.order != 0 ? p.quads * 24L : 0);
		return n;
	}

	/** As if nothing had been done. */
	public void reset() {
		free();
		links = Grid.OPEN;
		animations = 0;
		payload = null;
	}

	void free() {
		for (int i = 0; i < parts.length; i++) {
			Part p = parts[i];
			if (p == null) continue;
			if (p.address != 0) MemoryUtil.nmemFree(p.address);
			if (p.order != 0) MemoryUtil.nmemFree(p.order);
			parts[i] = null;
		}
	}
}
