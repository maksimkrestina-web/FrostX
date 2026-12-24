package dev.nitrogenium.engine;

import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * Turns the vertices the game's block renderer writes into the engine's format ({@link Format}) and groups the quads by
 * the side they face. One per worker thread.
 */
public final class Packer {
	private byte[] side = new byte[4096];
	private final int[] count = new int[Layer.GROUPS], at = new int[Layer.GROUPS];
	private long[] keys = new long[256];

	/** How the game's vertices are laid out: size of one, and where in it things are. */
	public record Source(int stride, int position, int color, int texture, int light) {
	}

	/**
	 * Adds a layer to the mesh.
	 *
	 * @param from     first vertex, quads of four
	 * @param cameraX  camera relative to the section, for the first order of a sorted layer
	 */
	public void pack(Mesh mesh, int layer, boolean sorted, Format format, Source s, long from, int quads, float cameraX, float cameraY, float cameraZ) {
		if (quads <= 0) return;
		int groups = Layer.GROUPS, stride = s.stride, p = s.position;
		Mesh.Part part = new Mesh.Part();
		part.quads = quads;
		long size = part.size = (long) quads * format.quad, out = part.address = MemoryUtil.nmemAllocChecked(size);
		mesh.parts[layer] = part;
		int section = mesh.local() << 24;
		boolean wide = format == Format.WIDE;
		if (sorted) {
			for (int q = 0; q < quads; q++) write(from + (long) q * 4 * stride, out + (long) q * format.quad, s, section, wide);
			spread(part, quads);
			sort(mesh, part, from, s, quads, cameraX, cameraY, cameraZ);
			return;
		}
		if (side.length < quads) side = new byte[quads * 2];
		Arrays.fill(count, 0);
		int most = 0;
		for (int q = 0; q < quads; q++) {
			int g = side(from + (long) q * 4 * stride + p, stride);
			side[q] = (byte) g;
			most = Math.max(most, ++count[g]);
		}
		if (most > 0xFFFF) { // more than a group's number can say (no real section has that many)
			spread(part, quads);
			Arrays.fill(side, 0, quads, (byte) 0);
			Arrays.fill(count, 0);
		} else {
			part.low = count[0] | (long) count[1] << 16 | (long) count[2] << 32 | (long) count[3] << 48;
			part.high = count[4] | (long) count[5] << 16 | (long) count[6] << 32;
		}
		int sum = 0;
		for (int g = 0; g < groups; g++) {
			at[g] = sum;
			sum += count[g];
		}
		for (int q = 0; q < quads; q++) write(from + (long) q * 4 * stride, out + (long) at[side[q]]++ * format.quad, s, section, wide);
	}

	/** Quads without a side of their own: always drawn. */
	static void spread(Mesh.Part p, int quads) {
		if (quads <= 0xFFFF) {
			p.low = (long) quads << 48;
			p.high = 0;
			return;
		}
		long low = 0, high = Layer.ALL;
		for (int g = 0; g < Layer.GROUPS && quads > 0; g++) {
			long n = Math.min(quads, 0xFFFF);
			quads -= (int) n;
			if (g < 4) low |= n << (g << 4);
			else high |= n << (g - 4 << 4);
		}
		p.low = low;
		p.high = high;
		p.quads -= quads;
	}

	private static int side(long v, int stride) {
		long b = v + stride, c = b + stride, d = c + stride;
		return side(MemoryUtil.memGetFloat(v), MemoryUtil.memGetFloat(v + 4), MemoryUtil.memGetFloat(v + 8), MemoryUtil.memGetFloat(b), MemoryUtil.memGetFloat(b + 4), MemoryUtil.memGetFloat(b + 8),
				MemoryUtil.memGetFloat(c), MemoryUtil.memGetFloat(c + 4), MemoryUtil.memGetFloat(c + 8), MemoryUtil.memGetFloat(d), MemoryUtil.memGetFloat(d + 4), MemoryUtil.memGetFloat(d + 8));
	}

	/** Which side a quad faces; {@link Layer#NONE} if it is slanted or stands out of the section on the far side. */
	public static int side(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2, float x3, float y3, float z3) {
		float ax = x2 - x0, ay = y2 - y0, az = z2 - z0, bx = x3 - x1, by = y3 - y1, bz = z3 - z1;
		float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
		float lx = Math.abs(nx), ly = Math.abs(ny), lz = Math.abs(nz);
		if (ly > lx && ly > lz) {
			if (lx + lz > ly * 1e-3f) return Layer.NONE;
			if (ny > 0f) return Math.min(Math.min(y0, y1), Math.min(y2, y3)) >= 0f ? Layer.UP : Layer.NONE;
			return Math.max(Math.max(y0, y1), Math.max(y2, y3)) <= 16f ? Layer.DOWN : Layer.NONE;
		}
		if (lx > lz) {
			if (ly + lz > lx * 1e-3f) return Layer.NONE;
			if (nx > 0f) return Math.min(Math.min(x0, x1), Math.min(x2, x3)) >= 0f ? Layer.EAST : Layer.NONE;
			return Math.max(Math.max(x0, x1), Math.max(x2, x3)) <= 16f ? Layer.WEST : Layer.NONE;
		}
		if (lx + ly > lz * 1e-3f || lz == 0f) return Layer.NONE;
		if (nz > 0f) return Math.min(Math.min(z0, z1), Math.min(z2, z3)) >= 0f ? Layer.SOUTH : Layer.NONE;
		return Math.max(Math.max(z0, z1), Math.max(z2, z3)) <= 16f ? Layer.NORTH : Layer.NONE;
	}

	private static void write(long v, long out, Source s, int section, boolean wide) {
		int stride = s.stride;
		for (int i = 0; i < 4; i++, v += stride) {
			long p = v + s.position, t = v + s.texture;
			int color = MemoryUtil.memGetInt(v + s.color), light = MemoryUtil.memGetInt(v + s.light);
			vertex(out, MemoryUtil.memGetFloat(p), MemoryUtil.memGetFloat(p + 4), MemoryUtil.memGetFloat(p + 8), color & 0xFFFFFF | section, light,
					MemoryUtil.memGetFloat(t), MemoryUtil.memGetFloat(t + 4));
			if (wide) {
				MemoryUtil.memPutInt(out + 16, color >>> 24 | light & 0xFF00 | (light >>> 24) << 16);
				out += 20;
			} else {
				out += 16;
			}
		}
	}

	/** {@code tint}: red in the lowest byte, the section in the highest. {@code light}: as the game packs it. */
	static void vertex(long out, float x, float y, float z, int tint, int light, float u, float v) {
		MemoryUtil.memPutInt(out, place(x) | place(y) << 16);
		MemoryUtil.memPutInt(out + 4, place(z) | light(light));
		MemoryUtil.memPutInt(out + 8, tint);
		MemoryUtil.memPutInt(out + 12, texture(u) | texture(v) << 16);
	}

	/** The light of a vertex in the word it shares with z. */
	public static int light(int light) {
		return (light & 0xFF) << 15 & 0x7F0000 | (light & 0xFF0000) << 6 & 0x3F800000;
	}

	/** A coordinate relative to the section. */
	public static int place(float at) {
		int i = (int) ((at + 8f) * 2048f + 0.5f);
		return i < 0 ? 0 : Math.min(i, 65535);
	}

	public static int texture(float at) {
		int i = (int) (at * 65536f + 0.5f);
		return i < 0 ? 0 : Math.min(i, 65535);
	}

	/** Finds out whether the order of the quads matters, and makes the first one. */
	private void sort(Mesh mesh, Mesh.Part part, long from, Source s, int quads, float cx, float cy, float cz) {
		float[] centers = new float[quads * 3];
		int stride = s.stride, axis = -1;
		float plane = 0f;
		boolean flat = true;
		for (int q = 0; q < quads; q++) {
			long v = from + (long) q * 4 * stride + s.position, w = v + 2L * stride;
			for (int k = 0; k < 3; k++) {
				centers[q * 3 + k] = (MemoryUtil.memGetFloat(v + k * 4) + MemoryUtil.memGetFloat(w + k * 4)) * 0.5f;
			}
			if (!flat) continue;
			int g = side(v, stride), a = g == Layer.UP || g == Layer.DOWN ? 1 : g == Layer.EAST || g == Layer.WEST ? 0 : g == Layer.NONE ? 3 : 2;
			if (a == 3 || axis >= 0 && a != axis) flat = false;
			else if (axis < 0) plane = centers[q * 3 + (axis = a)];
			else if (Math.abs(centers[q * 3 + a] - plane) > 1e-3f) flat = false;
		}
		if (flat) return;
		part.centers = centers;
		part.order = MemoryUtil.nmemAllocChecked(quads * 24L);
		order(centers, quads, cx, cy, cz, part.order);
		mesh.sortX = cx;
		mesh.sortY = cy;
		mesh.sortZ = cz;
	}

	/** The same for quads that are in the engine's format already. */
	void sort(Mesh mesh, Mesh.Part part, int stride, float cx, float cy, float cz) {
		int quads = part.quads;
		long p = part.address;
		int first = MemoryUtil.memGetInt(p), firstZ = MemoryUtil.memGetInt(p + 4), xy = 0, z = 0;
		for (long v = p, end = p + (long) quads * 4 * stride; v < end; v += stride) {
			xy |= MemoryUtil.memGetInt(v) ^ first;
			z |= MemoryUtil.memGetInt(v + 4) ^ firstZ;
		}
		// all in one plane: none can hide another
		if ((xy & 0xFFFF) == 0 || xy >>> 16 == 0 || (z & 0xFFFF) == 0) return;
		float[] centers = new float[quads * 3];
		for (int q = 0; q < quads; q++) {
			long v = p + (long) q * 4 * stride, w = v + 2L * stride;
			int a = MemoryUtil.memGetInt(v), b = MemoryUtil.memGetInt(w);
			centers[q * 3] = ((a & 0xFFFF) + (b & 0xFFFF)) * (0.5f / 2048f) - 8f;
			centers[q * 3 + 1] = ((a >>> 16) + (b >>> 16)) * (0.5f / 2048f) - 8f;
			centers[q * 3 + 2] = ((MemoryUtil.memGetInt(v + 4) & 0xFFFF) + (MemoryUtil.memGetInt(w + 4) & 0xFFFF)) * (0.5f / 2048f) - 8f;
		}
		part.centers = centers;
		part.order = MemoryUtil.nmemAllocChecked(quads * 24L);
		order(centers, quads, cx, cy, cz, part.order);
		mesh.sortX = cx;
		mesh.sortY = cy;
		mesh.sortZ = cz;
	}

	/** Writes the indices of the quads, the farthest first. */
	void order(float[] centers, int quads, float cx, float cy, float cz, long out) {
		if (keys.length < quads) keys = new long[quads * 2];
		long[] k = keys;
		for (int q = 0; q < quads; q++) {
			float x = centers[q * 3] - cx, y = centers[q * 3 + 1] - cy, z = centers[q * 3 + 2] - cz;
			// the bits of positive numbers sort like the numbers; the smallest key is the farthest quad
			k[q] = (long) ~Float.floatToRawIntBits(x * x + y * y + z * z) << 32 | q;
		}
		Arrays.sort(k, 0, quads);
		for (int i = 0; i < quads; i++) Painter.quad(out + i * 24L, (int) k[i]);
	}
}
