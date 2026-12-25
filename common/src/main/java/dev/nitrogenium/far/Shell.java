package dev.nitrogenium.far;

import java.util.Arrays;

import static dev.nitrogenium.far.Field.N;

/**
 * The visible surface of a field as quads. Sides that look the same and lie next to each other become one quad: first along
 * a row, for the tops then row by row. One of these belongs to one thread.
 * <p>A vertex is three numbers: place (x and z 7 bits each, half a block more for each, height in half blocks 16 bits),
 * texture (16 bits) with side, light, kind and whether it is a plant, and colour.
 */
final class Shell {
	static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	/** Upright pictures through the middle of a block, seen along z and along x. */
	static final int ACROSS_Z = 6, ACROSS_X = 7;
	/** What goes into a mesh: plants, fences and the like. */
	static final int PLANTS = 1, SHAPES = 2;
	/** The order of the sides in a mesh: from anywhere a few neighbouring parts are enough. */
	static final int[] ORDER = {NORTH, WEST, UP, SOUTH, EAST, DOWN};
	static final int INTS = 12;

	/** Textures and colours of what a palette number stands for. */
	interface Skin {
		/** Texture (from bit 32) and tint. */
		long skin(int matter, int side);

		/** A plant, not a fence or a torch. */
		boolean plant(int matter);
	}

	/** Quads of what is solid, of the water, and of what is thin. */
	static final class Mesh {
		int[] solid, water, thin;
		/** Quads of {@link #thin} that are plants; they come first. */
		int plants;
		/** Where each part of {@link #ORDER} ends in {@link #solid}, in quads. */
		final int[] ends = new int[6];
		int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
		short[] heights;

		int quads() {
			return (solid.length + water.length + thin.length) / INTS;
		}
	}

	private int[] out = new int[INTS * 4096];
	private int count;
	private int low, high;
	private Skin skin;

	/** Pieces that may still grow: where they began, how high, how they look. */
	private int open;
	private int[] from = new int[64], y0 = new int[64], y1 = new int[64], look = new int[64];
	private int fresh;
	private int[] from2 = new int[64], y02 = new int[64], y12 = new int[64], look2 = new int[64];

	/** Strips of tops of the row before and of this one: from x, to x, first row; a chain for each x. */
	private int strips, strips2;
	private int[] sx0 = new int[256], sx1 = new int[256], sz = new int[256], sy = new int[256], sl = new int[256], next = new int[256];
	private int[] tx0 = new int[256], tx1 = new int[256], tz = new int[256], ty = new int[256], tl = new int[256], next2 = new int[256];
	private int[] head = new int[N], head2 = new int[N];

	/**
	 * @param around the fields to the north, south, west and east, null where nothing is known
	 * @param skin   null if the field carries colours
	 * @param floor  what lies on this height is not looked at from below
	 * @param what   {@link #PLANTS}, {@link #SHAPES}
	 * @param cut    everything above is taken off, to look under a roof
	 */
	Mesh make(Field f, Field[] around, int level, Skin skin, int floor, int cut, int what) {
		if (cut < Field.UP - 1) {
			f = cut(f, cut);
			around = around.clone();
			for (int i = 0; i < 4; i++) if (around[i] != null) around[i] = cut(around[i], cut);
		}
		this.skin = skin;
		low = Integer.MAX_VALUE;
		high = Integer.MIN_VALUE;
		Mesh m = new Mesh();
		int skirt = 2 << level;
		for (int wet = 0; wet < 2; wet++) {
			count = 0;
			for (int i = 0; i < 6; i++) {
				int side = ORDER[i];
				if (side >= NORTH) sides(f, around[side - NORTH], side, wet == 1, skirt);
				else if (side == UP || wet == 0) flat(f, wet == 1, side == UP, floor * 2);
				if (wet == 0) m.ends[i] = count / INTS;
			}
			int[] made = Arrays.copyOf(out, count);
			if (wet == 0) m.solid = made;
			else m.water = made;
		}
		count = 0;
		if (level == 0 && what != 0) {
			for (int things = PLANTS; things <= SHAPES; things <<= 1) {
				if ((what & things) != 0) {
					thin(f, true, things);
					thin(f, false, things);
				}
				if (things == PLANTS) m.plants = count / INTS;
			}
		}
		m.thin = Arrays.copyOf(out, count);
		low >>= 1;
		high = high + 1 >> 1;
		m.low = low;
		m.high = high;
		m.heights = new short[N * N];
		for (int i = 0; i < N * N; i++) m.heights[i] = (short) f.height(i % N, i / N, Short.MIN_VALUE);
		return m;
	}

	static Field cut(Field f, int cut) {
		int[] start = new int[N * N + 1];
		long[] runs = new long[f.runs.length];
		int n = 0;
		for (int i = 0; i < N * N; i++) {
			start[i] = n;
			for (int k = f.start[i]; k < f.start[i + 1]; k++) {
				long r = f.runs[k];
				if (Field.bottom(r) >= cut) continue;
				if (Field.top(r) > cut) r = r & ~(4095L << 44 | Field.LOWER) | (long) (cut + Field.UP) << 44;
				runs[n++] = r;
			}
		}
		start[N * N] = n;
		return new Field(start, Arrays.copyOf(runs, n));
	}

	private static boolean water(long run) {
		return Field.kind(run) == Field.WATER;
	}

	private static boolean thin(long run) {
		return Field.kind(run) == Field.THIN;
	}

	// ---------------------------------------------------------------- plants and fences

	private void thin(Field f, boolean alongX, int what) {
		for (int line = 0; line < N; line++) {
			open = 0;
			for (int along = 0; along < N; along++) {
				int i = alongX ? line * N + along : along * N + line;
				fresh = 0;
				for (int k = f.start[i]; k < f.start[i + 1]; k++) {
					long run = f.runs[k];
					if (thin(run) && (what & (skin.plant(Field.matter(run)) ? PLANTS : SHAPES)) != 0) fresh(along, Field.bottom2(run), Field.top2(run), Field.look(run));
				}
				grow(along, line, alongX ? ACROSS_Z : ACROSS_X);
			}
			fresh = 0;
			grow(N, line, alongX ? ACROSS_Z : ACROSS_X);
		}
	}

	// ---------------------------------------------------------------- upright

	private void sides(Field f, Field beside, int side, boolean wet, int skirt) {
		boolean alongX = side == NORTH || side == SOUTH;
		int step = side == NORTH ? -N : side == SOUTH ? N : side == WEST ? -1 : 1;
		for (int line = 0; line < N; line++) {
			boolean border = line == ((side & 1) == 0 ? 0 : N - 1);
			open = 0;
			for (int along = 0; along < N; along++) {
				int i = alongX ? line * N + along : along * N + line;
				fresh = 0;
				int a = f.start[i], b = f.start[i + 1];
				if (a < b) {
					Field o = border ? beside : f;
					int j = border ? i - step * (N - 1) : i + step;
					if (o == null) for (int k = a; k < b; k++) {
						if (!thin(f.runs[k]) && water(f.runs[k]) == wet) fresh(along, Field.bottom2(f.runs[k]), Field.top2(f.runs[k]), Field.look(f.runs[k]));
					}
					else shown(f, a, b, o, o.start[j], o.start[j + 1], along, wet, border && !wet ? skirt : 0);
				}
				grow(along, line, side);
			}
			fresh = 0;
			grow(N, line, side);
		}
	}

	/** The parts of a column's sides that the column next to it leaves open. */
	private void shown(Field f, int a, int b, Field o, int c, int d, int along, boolean wet, int skirt) {
		for (int k = a; k < b; k++) {
			long run = f.runs[k];
			if (thin(run) || water(run) != wet) continue;
			int top = Field.top2(run), bottom = Field.bottom2(run), look = Field.look(run);
			while (c < d && Field.bottom2(o.runs[c]) >= top) c++;
			for (int e = c; e < d && top > bottom; e++) {
				long other = o.runs[e];
				if (thin(other) || !wet && water(other)) continue;
				int t = Field.top2(other), u = Field.bottom2(other);
				if (t <= bottom) break;
				t = Math.max(u, t - skirt);
				if (t < top) fresh(along, Math.max(t, bottom), top, look);
				top = Math.min(top, u);
			}
			if (top > bottom) fresh(along, bottom, top, look);
		}
	}

	private void fresh(int along, int bottom, int top, int l) {
		if (bottom >= top) return;
		if (fresh == from2.length) {
			int n = fresh * 2;
			from2 = Arrays.copyOf(from2, n);
			y02 = Arrays.copyOf(y02, n);
			y12 = Arrays.copyOf(y12, n);
			look2 = Arrays.copyOf(look2, n);
			from = Arrays.copyOf(from, n);
			y0 = Arrays.copyOf(y0, n);
			y1 = Arrays.copyOf(y1, n);
			look = Arrays.copyOf(look, n);
		}
		from2[fresh] = along;
		y02[fresh] = bottom;
		y12[fresh] = top;
		look2[fresh++] = l;
	}

	/** What goes on in this column goes on; the rest is done. */
	private void grow(int along, int line, int side) {
		for (int i = 0; i < open; i++) {
			boolean on = false;
			for (int j = 0; j < fresh; j++) {
				if (y02[j] == y0[i] && y12[j] == y1[i] && look2[j] == look[i]) {
					from2[j] = Math.min(from2[j], from[i]);
					on = true;
					break;
				}
			}
			if (!on) upright(from[i], along, y0[i], y1[i], line, side, look[i]);
		}
		int[] t = from;
		from = from2;
		from2 = t;
		t = y0;
		y0 = y02;
		y02 = t;
		t = y1;
		y1 = y12;
		y12 = t;
		t = look;
		look = look2;
		look2 = t;
		open = fresh;
	}

	private void upright(int a, int b, int bottom, int top, int line, int side, int l) {
		skin(l, side);
		switch (side) {
			case SOUTH -> quad(a, top, line + 1, a, bottom, line + 1, b, bottom, line + 1, b, top, line + 1);
			case NORTH -> quad(b, top, line, b, bottom, line, a, bottom, line, a, top, line);
			case ACROSS_Z -> {
				half = 0x8000;
				quad(a, top, line, a, bottom, line, b, bottom, line, b, top, line);
				half = 0;
			}
			case ACROSS_X -> {
				half = 0x4000;
				quad(line, top, b, line, bottom, b, line, bottom, a, line, top, a);
				half = 0;
			}
			case EAST -> quad(line + 1, top, b, line + 1, bottom, b, line + 1, bottom, a, line + 1, top, a);
			default -> quad(line, top, a, line, bottom, a, line, bottom, b, line, top, b);
		}
		low = Math.min(low, bottom);
		high = Math.max(high, top);
	}

	// ---------------------------------------------------------------- lying

	private void flat(Field f, boolean wet, boolean up, int floor) {
		strips = 0;
		Arrays.fill(head, -1);
		for (int z = 0; z <= N; z++) {
			strips2 = 0;
			Arrays.fill(head2, -1);
			if (z < N) row(f, z, wet, up, floor);
			// what goes on in this row goes on
			for (int i = 0; i < strips; i++) {
				boolean on = false;
				for (int j = head2[sx0[i]]; j >= 0; j = next2[j]) {
					if (tx1[j] == sx1[i] && ty[j] == sy[i] && tl[j] == sl[i]) {
						tz[j] = sz[i];
						on = true;
						break;
					}
				}
				if (!on) lying(sx0[i], sx1[i], sz[i], z, sy[i], sl[i], up);
			}
			int[] t;
			t = sx0; sx0 = tx0; tx0 = t;
			t = sx1; sx1 = tx1; tx1 = t;
			t = sz; sz = tz; tz = t;
			t = sy; sy = ty; ty = t;
			t = sl; sl = tl; tl = t;
			t = next; next = next2; next2 = t;
			t = head; head = head2; head2 = t;
			strips = strips2;
		}
	}

	private void row(Field f, int z, boolean wet, boolean up, int floor) {
		open = 0;
		for (int x = 0; x <= N; x++) {
			fresh = 0;
			if (x < N) {
				int a = f.start[z * N + x], b = f.start[z * N + x + 1];
				for (int k = a; k < b; k++) {
					long run = f.runs[k];
					if (thin(run) || water(run) != wet) continue;
					int y;
					if (up) {
						y = Field.top2(run);
						if (k > a && Field.bottom2(f.runs[k - 1]) == y && !thin(f.runs[k - 1]) && (wet || !water(f.runs[k - 1]))) continue;
					} else {
						y = Field.bottom2(run);
						if (y <= floor || k + 1 < b && Field.top2(f.runs[k + 1]) == y && !water(f.runs[k + 1]) && !thin(f.runs[k + 1])) continue;
					}
					fresh(x, y, y + 1, Field.look(run));
				}
			}
			for (int i = 0; i < open; i++) {
				boolean on = false;
				for (int j = 0; j < fresh; j++) {
					if (y02[j] == y0[i] && look2[j] == look[i]) {
						from2[j] = from[i];
						on = true;
						break;
					}
				}
				if (!on) strip(from[i], x, z, y0[i], look[i]);
			}
			int[] t;
			t = from; from = from2; from2 = t;
			t = y0; y0 = y02; y02 = t;
			t = y1; y1 = y12; y12 = t;
			t = look; look = look2; look2 = t;
			open = fresh;
		}
	}

	private void strip(int x0, int x1, int z, int y, int l) {
		if (strips2 == tx0.length) {
			int n = strips2 * 2;
			tx0 = Arrays.copyOf(tx0, n);
			tx1 = Arrays.copyOf(tx1, n);
			tz = Arrays.copyOf(tz, n);
			ty = Arrays.copyOf(ty, n);
			tl = Arrays.copyOf(tl, n);
			next2 = Arrays.copyOf(next2, n);
			sx0 = Arrays.copyOf(sx0, n);
			sx1 = Arrays.copyOf(sx1, n);
			sz = Arrays.copyOf(sz, n);
			sy = Arrays.copyOf(sy, n);
			sl = Arrays.copyOf(sl, n);
			next = Arrays.copyOf(next, n);
		}
		int i = strips2++;
		tx0[i] = x0;
		tx1[i] = x1;
		tz[i] = z;
		ty[i] = y;
		tl[i] = l;
		next2[i] = head2[x0];
		head2[x0] = i;
	}

	private void lying(int x0, int x1, int z0, int z1, int y, int l, boolean up) {
		skin(l, up ? UP : DOWN);
		if (up) quad(x0, y, z0, x0, y, z1, x1, y, z1, x1, y, z0);
		else quad(x1, y, z0, x1, y, z1, x0, y, z1, x0, y, z0);
		low = Math.min(low, y);
		high = Math.max(high, y);
	}

	// ---------------------------------------------------------------- vertices

	private int second, colour, half;

	private void skin(int look, int side) {
		int rgb = look & 0xffffff, texture = 0, plant = side >= ACROSS_Z && skin.plant(rgb) ? 1 << 11 : 0;
		if (skin != null) {
			long s = skin.skin(rgb, side);
			texture = (int) (s >>> 32) & 0xffff;
			rgb = (int) s & 0xffffff;
		}
		second = texture | (side | (look >>> 24) << 3 | plant) << 16;
		colour = 0xff000000 | (rgb & 255) << 16 | rgb & 0xff00 | rgb >> 16;
	}

	private void quad(int xa, int ya, int za, int xb, int yb, int zb, int xc, int yc, int zc, int xd, int yd, int zd) {
		if (count + INTS > out.length) out = Arrays.copyOf(out, out.length * 2);
		vertex(xa, ya, za);
		vertex(xb, yb, zb);
		vertex(xc, yc, zc);
		vertex(xd, yd, zd);
	}

	private void vertex(int x, int y, int z) {
		out[count++] = x | z << 7 | half | y << 16;
		out[count++] = second;
		out[count++] = colour;
	}
}
