package dev.nitrogenium.render.vertex;

import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * A box of a creature's model, prepared once. The game turns every corner of every side anew and hands it over number by
 * number; here each corner is turned once and then put down four times per side.
 */
public final class Shape {
	/** Bytes of a vertex: x y z, colour, u v, overlay, light, normal. */
	public static final int VERTEX = 36;
	/** Corners of the box being written, 16 bytes each: x y z, colour. Render thread only. */
	private static final int MOST = 24;
	private static final long CORNERS = MemoryUtil.nmemAllocChecked(MOST * 16L);

	/** How many vertices it has. */
	public final int vertices;
	/** x y z of every corner, in blocks. */
	private final float[] at;
	/** For every vertex: 16 times the number of its corner. */
	private final char[] corner;
	private final float[] uv;
	/** For every side where it looks: down, up, north, south, west, east as 0..5. */
	private final byte[] sides;

	private Shape(float[] at, char[] corner, float[] uv, byte[] sides) {
		this.at = at;
		this.corner = corner;
		this.uv = uv;
		this.sides = sides;
		vertices = corner.length;
	}

	/**
	 * @param points x y z u v of every vertex, four for each side
	 * @param sides  where each side looks, see {@link #side}
	 * @return null if this is not a shape that can be prepared
	 */
	public static Shape of(float[] points, byte[] sides) {
		int n = sides.length * 4, found = 0;
		if (n == 0 || n > MOST || points.length != n * 5) return null;
		float[] at = new float[n * 3], uv = new float[n * 2];
		char[] corner = new char[n];
		for (byte s : sides) if (s < 0) return null;
		for (int v = 0; v < n; v++) {
			float x = points[v * 5], y = points[v * 5 + 1], z = points[v * 5 + 2];
			int c = 0;
			while (c < found && (at[c * 3] != x || at[c * 3 + 1] != y || at[c * 3 + 2] != z)) c++;
			if (c == found) {
				at[c * 3] = x;
				at[c * 3 + 1] = y;
				at[c * 3 + 2] = z;
				found++;
			}
			corner[v] = (char) (c * 16);
			uv[v * 2] = points[v * 5 + 3];
			uv[v * 2 + 1] = points[v * 5 + 4];
		}
		return new Shape(Arrays.copyOf(at, found * 3), corner, uv, sides);
	}

	/** The number of an axis direction, -1 for any other. */
	public static byte side(float x, float y, float z) {
		if (x == 0f && z == 0f) return (byte) (y == -1f ? 0 : y == 1f ? 1 : -1);
		if (x == 0f && y == 0f) return (byte) (z == -1f ? 2 : z == 1f ? 3 : -1);
		if (y == 0f && z == 0f) return (byte) (x == -1f ? 4 : x == 1f ? 5 : -1);
		return -1;
	}

	/**
	 * Writes all sides.
	 *
	 * @param m00     the pose, column by column
	 * @param normals the six directions as the pose turns them, packed
	 * @param light   overlay below, light above
	 * @param u       a texture inside an atlas begins here and is {@code du} wide; 0 and 1 if there is no atlas
	 */
	void write(long p, float m00, float m01, float m02, float m10, float m11, float m12, float m20, float m21, float m22, float m30, float m31, float m32, int[] normals, int color, long light,
			float u, float du, float v, float dv) {
		float[] at = this.at;
		long corners = CORNERS;
		for (int j = 0, n = at.length - 2; j < n; j += 3, corners += 16) {
			float x = at[j], y = at[j + 1], z = at[j + 2];
			MemoryUtil.memPutFloat(corners, m00 * x + (m10 * y + (m20 * z + m30)));
			MemoryUtil.memPutFloat(corners + 4, m01 * x + (m11 * y + (m21 * z + m31)));
			MemoryUtil.memPutFloat(corners + 8, m02 * x + (m12 * y + (m22 * z + m32)));
			MemoryUtil.memPutInt(corners + 12, color);
		}
		corners = CORNERS;
		char[] corner = this.corner;
		float[] uv = this.uv;
		int i = 0;
		for (byte side : sides) {
			int normal = normals[side];
			for (int end = i + 4; i < end; i++, p += VERTEX) {
				long c = corners + corner[i];
				MemoryUtil.memPutLong(p, MemoryUtil.memGetLong(c));
				MemoryUtil.memPutLong(p + 8, MemoryUtil.memGetLong(c + 8));
				MemoryUtil.memPutFloat(p + 16, u + du * uv[i * 2]);
				MemoryUtil.memPutFloat(p + 20, v + dv * uv[i * 2 + 1]);
				MemoryUtil.memPutLong(p + 24, light);
				MemoryUtil.memPutInt(p + 32, normal);
			}
		}
	}

	/** A direction as the game stores it in a vertex. */
	static int pack(float x, float y, float z) {
		return part(x) | part(y) << 8 | part(z) << 16;
	}

	private static int part(float f) {
		return (int) (Math.max(-1f, Math.min(1f, f)) * 127f) & 0xFF;
	}

	/** The packed direction that points the other way. */
	static int opposite(int normal) {
		return -normal & 0xFF | -(normal >> 8) << 8 & 0xFF00 | -(normal >> 16) << 16 & 0xFF0000;
	}
}
