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
	/** A box with all its sides in the order the game makes them; mirrored ones have the corners of each side the other way round. */
	private final boolean box, mirrored;
	/** Such a box: one corner and how far it is to the others. */
	private float x, y, z, wide, high, deep;
	/** Texture coordinates of every vertex, u below v, as they are in the atlas they were last asked for. */
	private long[] placed;
	private float u0, du0, v0, dv0;

	private Shape(float[] at, char[] corner, float[] uv, byte[] sides) {
		this.at = at;
		this.corner = corner;
		this.uv = uv;
		this.sides = sides;
		vertices = corner.length;
		mirrored = vertices == 24 && box(MIRRORED);
		box = mirrored || vertices == 24 && box(BOX);
	}

	/** Corners of the sides of a box as the game lists them: 1 = the far end in x, 2 in y, 4 in z. */
	private static final int[] BOX = {5, 4, 0, 1, 3, 2, 6, 7, 0, 4, 6, 2, 1, 0, 2, 3, 5, 1, 3, 7, 4, 5, 7, 6}, MIRRORED = new int[24];

	static {
		for (int i = 0; i < 24; i++) MIRRORED[i ^ 3] = BOX[i];
	}

	/** Whether the corners follow this list; takes the measures of the box from it. */
	private boolean box(int[] order) {
		int near = -1, right = -1, up = -1, far = -1;
		for (int i = 0; i < 24; i++) {
			int c = corner[i] / 16 * 3;
			switch (order[i]) {
				case 0 -> near = c;
				case 1 -> right = c;
				case 2 -> up = c;
				case 4 -> far = c;
				default -> {
				}
			}
		}
		x = at[near];
		y = at[near + 1];
		z = at[near + 2];
		wide = at[right] - x;
		high = at[up + 1] - y;
		deep = at[far + 2] - z;
		for (int i = 0; i < 24; i++) {
			int c = corner[i] / 16 * 3, o = order[i];
			if (Math.abs(x + ((o & 1) == 0 ? 0f : wide) - at[c]) > 1e-5f || Math.abs(y + ((o & 2) == 0 ? 0f : high) - at[c + 1]) > 1e-5f || Math.abs(z + ((o & 4) == 0 ? 0f : deep) - at[c + 2]) > 1e-5f) return false;
		}
		return true;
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
		if (placed == null || u != u0 || du != du0 || v != v0 || dv != dv0) place(u, du, v, dv);
		long[] uv = placed;
		long tint = (long) color << 32;
		byte[] sides = this.sides;
		if (box) {
			// one corner is turned, the others are an edge away
			float x = this.x, y = this.y, z = this.z;
			float ax = m00 * x + (m10 * y + (m20 * z + m30)), ay = m01 * x + (m11 * y + (m21 * z + m31)), az = m02 * x + (m12 * y + (m22 * z + m32));
			float l = wide, ex = m00 * l, ey = m01 * l, ez = m02 * l;
			l = high;
			float bx = ax + m10 * l, by = ay + m11 * l, bz = az + m12 * l;
			l = deep;
			float gx = m20 * l, gy = m21 * l, gz = m22 * l;
			long a0 = both(ax, ay), a1 = one(az, tint), b0 = both(ax + ex, ay + ey), b1 = one(az + ez, tint);
			long c0 = both(bx, by), c1 = one(bz, tint), d0 = both(bx + ex, by + ey), d1 = one(bz + ez, tint);
			ax += gx;
			ay += gy;
			az += gz;
			bx += gx;
			by += gy;
			bz += gz;
			long e0 = both(ax, ay), e1 = one(az, tint), f0 = both(ax + ex, ay + ey), f1 = one(az + ez, tint);
			long g0 = both(bx, by), g1 = one(bz, tint), h0 = both(bx + ex, by + ey), h1 = one(bz + ez, tint);
			int i = 0, next = 1;
			if (mirrored) {
				i = 3;
				next = -1;
			}
			side(p, i, next, f0, f1, e0, e1, a0, a1, b0, b1, uv, light, normals[sides[0]]);
			side(p, i + 4, next, d0, d1, c0, c1, g0, g1, h0, h1, uv, light, normals[sides[1]]);
			side(p, i + 8, next, a0, a1, e0, e1, g0, g1, c0, c1, uv, light, normals[sides[2]]);
			side(p, i + 12, next, b0, b1, a0, a1, c0, c1, d0, d1, uv, light, normals[sides[3]]);
			side(p, i + 16, next, f0, f1, b0, b1, d0, d1, h0, h1, uv, light, normals[sides[4]]);
			side(p, i + 20, next, e0, e1, f0, f1, h0, h1, g0, g1, uv, light, normals[sides[5]]);
			return;
		}
		float[] at = this.at;
		long corners = CORNERS;
		for (int j = 0, n = at.length - 2; j < n; j += 3, corners += 16) {
			float x = at[j], y = at[j + 1], z = at[j + 2];
			MemoryUtil.memPutLong(corners, both(m00 * x + (m10 * y + (m20 * z + m30)), m01 * x + (m11 * y + (m21 * z + m31))));
			MemoryUtil.memPutLong(corners + 8, one(m02 * x + (m12 * y + (m22 * z + m32)), tint));
		}
		corners = CORNERS;
		char[] corner = this.corner;
		int i = 0;
		for (byte side : sides) {
			int normal = normals[side];
			for (int end = i + 4; i < end; i++, p += VERTEX) {
				long c = corners + corner[i];
				vertex(p, MemoryUtil.memGetLong(c), MemoryUtil.memGetLong(c + 8), uv[i], light, normal);
			}
		}
	}

	/** Four vertices, the first at place {@code i} of the shape, the others after or before it. */
	private static void side(long p, int i, int next, long a0, long a1, long b0, long b1, long c0, long c1, long d0, long d1, long[] uv, long light, int normal) {
		long step = (long) next * VERTEX;
		p += (long) i * VERTEX;
		vertex(p, a0, a1, uv[i], light, normal);
		p += step;
		i += next;
		vertex(p, b0, b1, uv[i], light, normal);
		p += step;
		i += next;
		vertex(p, c0, c1, uv[i], light, normal);
		vertex(p + step, d0, d1, uv[i + next], light, normal);
	}

	private static void vertex(long p, long place, long rest, long uv, long light, int normal) {
		MemoryUtil.memPutLong(p, place);
		MemoryUtil.memPutLong(p + 8, rest);
		MemoryUtil.memPutLong(p + 16, uv);
		MemoryUtil.memPutLong(p + 24, light);
		MemoryUtil.memPutInt(p + 32, normal);
	}

	private void place(float u, float du, float v, float dv) {
		long[] placed = new long[vertices];
		for (int i = 0; i < placed.length; i++) placed[i] = both(u + du * uv[i * 2], v + dv * uv[i * 2 + 1]);
		this.placed = placed;
		u0 = u;
		du0 = du;
		v0 = v;
		dv0 = dv;
	}

	private static long both(float a, float b) {
		return Float.floatToRawIntBits(a) & 0xFFFFFFFFL | (long) Float.floatToRawIntBits(b) << 32;
	}

	private static long one(float a, long above) {
		return Float.floatToRawIntBits(a) & 0xFFFFFFFFL | above;
	}

	/** A direction as the game stores it in a vertex; given 127 long. */
	static int pack(float x, float y, float z) {
		return (int) x & 0xFF | ((int) y & 0xFF) << 8 | ((int) z & 0xFF) << 16;
	}

	/** The packed direction that points the other way. */
	static int opposite(int normal) {
		return -normal & 0xFF | -(normal >> 8) << 8 & 0xFF00 | -(normal >> 16) << 16 & 0xFF0000;
	}
}
