package dev.nitrogenium.engine;

import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * The quads of a section while it is being made: one growing list for every layer and side, already in the engine's
 * format. One per worker thread; its memory is used again for the next section.
 */
public final class Quads implements AutoCloseable {
	/** The side a quad faces, for {@link #next}. Same numbers as in {@link Layer}. */
	public static final int WEST = Layer.WEST, NORTH = Layer.NORTH, UP = Layer.UP, NONE = Layer.NONE, EAST = Layer.EAST, SOUTH = Layer.SOUTH, DOWN = Layer.DOWN;
	private static final int FIRST = 16384;

	private final long[] base, at, end;
	private final Format[] formats;
	private final boolean[] sorted;
	private final int[] size;

	/** @param formats of each layer, {@code sorted}: the layers whose quads are drawn far to near */
	public Quads(Format[] formats, boolean[] sorted) {
		this.formats = formats;
		this.sorted = sorted;
		int n = formats.length * Layer.GROUPS;
		base = new long[n];
		at = new long[n];
		end = new long[n];
		size = new int[n];
		for (int i = 0; i < n; i++) size[i] = formats[i / Layer.GROUPS].quad;
	}

	/** Room for one more quad (four vertices of the layer's format). */
	public long next(int layer, int side) {
		int k = layer * Layer.GROUPS + side;
		long p = at[k], q = p + size[k];
		if (q > end[k]) return grow(k);
		at[k] = q;
		return p;
	}

	private long grow(int k) {
		long used = at[k] - base[k], room = Math.max(FIRST, (end[k] - base[k]) * 2);
		long p = base[k] == 0L ? MemoryUtil.nmemAllocChecked(room) : MemoryUtil.nmemReallocChecked(base[k], room);
		base[k] = p;
		end[k] = p + room;
		at[k] = p + used + size[k];
		return p + used;
	}

	/** Forgets all quads. */
	public void clear() {
		System.arraycopy(base, 0, at, 0, at.length);
	}

	/** Quads there are at the moment. */
	public int count() {
		int n = 0;
		for (int k = 0; k < at.length; k++) n += (int) ((at[k] - base[k]) / size[k]);
		return n;
	}

	/**
	 * Puts everything into the mesh.
	 *
	 * @param cameraX camera relative to the section, for the first order of a sorted layer
	 */
	public void finish(Mesh mesh, Packer packer, float cameraX, float cameraY, float cameraZ) {
		for (int l = 0; l < formats.length; l++) {
			int first = l * Layer.GROUPS, quad = formats[l].quad;
			long bytes = 0;
			boolean many = false;
			for (int k = first; k < first + Layer.GROUPS; k++) {
				long n = at[k] - base[k];
				bytes += n;
				many |= n / quad > 0xFFFF;
			}
			if (bytes == 0) continue;
			Mesh.Part part = new Mesh.Part();
			part.quads = (int) (bytes / quad);
			part.size = bytes;
			long p = part.address = MemoryUtil.nmemAllocChecked(bytes);
			mesh.parts[l] = part;
			for (int g = 0; g < Layer.GROUPS; g++) {
				int k = first + g;
				long n = at[k] - base[k];
				if (n == 0) continue;
				MemoryUtil.memCopy(base[k], p, n);
				p += n;
				long c = n / quad;
				if (g < 4) part.low |= c << (g << 4);
				else part.high |= c << (g - 4 << 4);
			}
			if (many || sorted[l]) Packer.spread(part, part.quads);
			if (sorted[l]) packer.sort(mesh, part, formats[l].stride, cameraX, cameraY, cameraZ);
		}
	}

	@Override
	public void close() {
		for (long p : base) if (p != 0L) MemoryUtil.nmemFree(p);
		Arrays.fill(base, 0L);
		Arrays.fill(at, 0L);
		Arrays.fill(end, 0L);
	}
}
