package dev.nitrogenium.mesh;

import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.engine.Quads;

/** One quad of a block's model, prepared: only the place of the block, light and tint are missing. */
final class Side {
	/** Directions are numbered as in the game: down, up, north, south, west, east. */
	private static final int[] GROUP = {Quads.DOWN, Quads.UP, Quads.NORTH, Quads.SOUTH, Quads.WEST, Quads.EAST};
	/** The four neighbours that shade a side: two opposite ones, then the other two. */
	static final int[][] AROUND = {{4, 5, 2, 3}, {5, 4, 2, 3}, {1, 0, 5, 4}, {4, 5, 0, 1}, {1, 0, 2, 3}, {0, 1, 2, 3}};
	/** Which of the four shaded corners the first vertex of a side is. */
	static final int[] TURN = {0, 2, 1, 0, 1, 3};

	/** Where the vertices are in the block, x below y, and z: 1/2048 block, from 8 blocks below. */
	final int xy0, xy1, xy2, xy3, z0, z1, z2, z3;
	/** Texture coordinates, u below v. */
	final int uv0, uv1, uv2, uv3;
	/** Where it looks, for light and shade. */
	final int looks;
	/** Place in {@link Looks#shade}. */
	final int shade;
	/** The engine's group. */
	final int group;
	/** Lies in one plane parallel to the block's side; {@code edge}: right on it. */
	final boolean flat, edge;
	/** Does not fill the block's side: how much each vertex has of the four corners, four numbers for each. Null if it does. */
	final float[] shares;
	/** The layer it is drawn in. */
	final int layer;
	/** Which tint it takes, -1 for none. */
	final int tint;
	/** Light of its own. */
	final int emission;
	/** Animated textures that only the terrain shows, a bit for each. */
	final long animated;
	/** For the shaders: where it really looks, and the heights of the vertices in the block. */
	final float nx, ny, nz, y0, y1, y2, y3;

	/** @param at     x y z of the four vertices
	 * @param shaded the direction whose shade it takes */
	Side(float[] at, int[] uv, int looks, int shaded, int layer, int tint, int emission, long animated) {
		this.layer = layer;
		this.looks = looks;
		this.tint = tint;
		this.emission = emission;
		this.animated = animated;
		shade = shaded * 2 + 1;
		xy0 = xy(at, 0);
		xy1 = xy(at, 1);
		xy2 = xy(at, 2);
		xy3 = xy(at, 3);
		z0 = Packer.place(at[2]);
		z1 = Packer.place(at[5]);
		z2 = Packer.place(at[8]);
		z3 = Packer.place(at[11]);
		uv0 = uv[0];
		uv1 = uv[1];
		uv2 = uv[2];
		uv3 = uv[3];
		y0 = at[1];
		y1 = at[4];
		y2 = at[7];
		y3 = at[10];

		// down, up, north, south, west, east: how far the quad reaches there
		float[] reach = {32f, -32f, 32f, -32f, 32f, -32f};
		for (int v = 0; v < 4; v++) {
			float x = at[v * 3], y = at[v * 3 + 1], z = at[v * 3 + 2];
			reach[0] = Math.min(reach[0], y);
			reach[1] = Math.max(reach[1], y);
			reach[2] = Math.min(reach[2], z);
			reach[3] = Math.max(reach[3], z);
			reach[4] = Math.min(reach[4], x);
			reach[5] = Math.max(reach[5], x);
		}
		int axis = looks & 6;
		flat = reach[axis] == reach[axis + 1];
		edge = (looks & 1) == 0 ? reach[axis] < 1.0E-4F : reach[axis + 1] > 0.9999F;
		boolean part = false;
		for (int a = 0; a < 6; a += 2) if (a != axis && (reach[a] >= 1.0E-4F || reach[a + 1] <= 0.9999F)) part = true;
		shares = part ? shares(looks, reach) : null;

		int g = Packer.side(at[0], at[1], at[2], at[3], at[4], at[5], at[6], at[7], at[8], at[9], at[10], at[11]);
		// what stands out of its block could stand out of the section
		boolean inside = true;
		for (int a = 0; a < 6; a += 2) if (reach[a] < 0f || reach[a + 1] > 1f) inside = false;
		group = inside ? g : Quads.NONE;

		float ax = at[3] - at[0], ay = at[4] - at[1], az = at[5] - at[2], bx = at[6] - at[0], by = at[7] - at[1], bz = at[8] - at[2];
		float x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx, l = (float) Math.sqrt(x * x + y * y + z * z);
		boolean real = l > 1e-6f;
		nx = real ? x / l : 0f;
		ny = real ? y / l : 0f;
		nz = real ? z / l : 0f;
	}

	/** The engine's group of a side that looks there. */
	static int group(int direction) {
		return GROUP[direction];
	}

	private static int xy(float[] at, int v) {
		return Packer.place(at[v * 3]) | Packer.place(at[v * 3 + 1]) << 16;
	}

	/** Light between the four corners is spread evenly: what a vertex gets depends on how near it is to each of them. */
	private static float[] shares(int looks, float[] reach) {
		int[] a = AROUND[looks];
		float[] shares = new float[16];
		for (int v = 0; v < 4; v++) {
			int corner = v + TURN[looks] & 3;
			// the corners lie between neighbours 0 and 3, 0 and 2, 1 and 2, 1 and 3
			float one = reach[a[corner < 2 ? 0 : 1]], other = reach[a[corner == 0 || corner == 3 ? 3 : 2]];
			shares[v * 4] = toward(a[0], one) * toward(a[3], other);
			shares[v * 4 + 1] = toward(a[0], one) * toward(a[2], other);
			shares[v * 4 + 2] = toward(a[1], one) * toward(a[2], other);
			shares[v * 4 + 3] = toward(a[1], one) * toward(a[3], other);
		}
		return shares;
	}

	private static float toward(int direction, float at) {
		return (direction & 1) == 1 ? at : 1f - at;
	}
}
