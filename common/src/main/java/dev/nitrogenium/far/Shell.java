package dev.nitrogenium.far;

import dev.nitrogenium.mesh.Models;

import java.util.Arrays;

import static dev.nitrogenium.far.Field.N;

/**
 * The visible surface of a field as quads. Sides that look the same and lie next to each other become one quad: first along
 * a row, for the tops then row by row. One of these belongs to one thread.
 * <p>A vertex is three numbers: place (x and z 7 bits each, half a block more for each, height in half blocks 16 bits),
 * texture (16 bits) with side, light, kind and whether it is a plant, and colour with the shade of its corner.
 * <p>Near the game's own chunks a field is made {@link #FINE}: corners are shaded and light runs over them as the game does it,
 * and everything that is not a cube comes with the quads of its real model.
 */
final class Shell {
	static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
	/** Upright pictures through the middle of a block, seen along z and along x. */
	static final int ACROSS_Z = 6, ACROSS_X = 7;
	/** What goes into a mesh: plants, fences and the like; everything as it is near by. */
	static final int PLANTS = 1, SHAPES = 2, FINE = 4;
	/** The order of the sides in a mesh: from anywhere a few neighbouring parts are enough. */
	static final int[] ORDER = {NORTH, WEST, UP, SOUTH, EAST, DOWN};
	static final int INTS = 12;
	/** The same for a quad of a real model: five numbers for each vertex. */
	static final int MODEL_INTS = 20;

	/** Forms of blocks: seen past; and a plant; a cube that does not fill its block; leaves; darkens the corners next to it. */
	static final int THIN = 1, PLANT = 2, SHAPED = 8, LEAF = 16, DIMS = 32;
	/** Leaves that are drawn with holes now; also between two blocks of them. */
	static final int HOLES = 64, INNER = 128;
	/** Added to a side: the picture with the holes. */
	static final int HOLED = 16;
	/** Only while a mesh is made: a run of leaves with holes; nothing behind them is hidden. */
	private static final long LEAVES = 1L << 60;
	/** What is drawn at once: what is solid, water, leaves with holes. */
	private static final int GROUND = 0, WET = 1, LEAFY = 2;

	/** Textures and colours of what a palette number stands for. */
	interface Skin {
		/** Texture (from bit 32) and tint. */
		long skin(int matter, int side);

		/** A plant, not a fence or a torch. */
		boolean plant(int matter);

		/** {@link #THIN}, {@link #SHAPED}... */
		int form(int matter);

		/** Its real model at a place of the world; false if there is none. */
		boolean model(int matter, int x, int y, int z, Models.To to);

		/** The colour the biome gives it. */
		int tint(int matter);
	}

	/** Quads of what is solid, of the water, of what is thin (of leaves with holes, if it is {@link #FINE}), and of real models. */
	static final class Mesh {
		int[] solid, water, thin, model;
		/** Quads of {@link #thin} that are plants; they come first. The same for {@link #model}. */
		int plants, modelPlants;
		/** Where each part of {@link #ORDER} ends in {@link #solid}, in quads. */
		final int[] ends = new int[6];
		int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
		short[] heights;

		int quads() {
			return (solid.length + water.length + thin.length) / INTS + model.length / MODEL_INTS;
		}

		int bytes() {
			return (solid.length + water.length + thin.length + model.length) * 4;
		}
	}

	private static final int[] NOTHING = new int[0];

	private int[] out = new int[INTS * 4096];
	private int count;
	private int low, high;
	private Skin skin;

	/** Pieces that may still grow: where they began, how high, how they look, light and shade of their corners. */
	private int open;
	private int[] from = new int[64], y0 = new int[64], y1 = new int[64], look = new int[64];
	private long[] mark = new long[64];
	private int fresh;
	private int[] from2 = new int[64], y02 = new int[64], y12 = new int[64], look2 = new int[64];
	private long[] mark2 = new long[64];

	/** Strips of tops of the row before and of this one: from x, to x, first row; a chain for each x. */
	private int strips, strips2;
	private int[] sx0 = new int[256], sx1 = new int[256], sz = new int[256], sy = new int[256], sl = new int[256], next = new int[256];
	private int[] tx0 = new int[256], tx1 = new int[256], tz = new int[256], ty = new int[256], tl = new int[256], next2 = new int[256];
	private long[] sm = new long[256], tm = new long[256];
	private int[] head = new int[N], head2 = new int[N];

	/** Fine: this field with one column more around it. */
	private static final int E = N + 2;
	private final long[][] runs = new long[E * E][];
	private final int[] first = new int[E * E], last = new int[E * E];
	private boolean fine;
	/** Some leaves have holes; the game also draws the sides where they touch. */
	private boolean leafy, inner;
	/** The columns before and behind the one whose sides are looked at, for leaves behind leaves; -1: unknown. */
	private int beyondAt = -1, behindAt = -1;

	/**
	 * @param around the fields to the north, south, west and east, for {@link #FINE} also those across the corners (north before
	 *               south, west before east); null where nothing is known
	 * @param skin   null if the field carries colours
	 * @param floor  what lies on this height is not looked at from below
	 * @param what   {@link #PLANTS}, {@link #SHAPES}, {@link #FINE}
	 * @param cut    everything above is taken off, to look under a roof
	 * @param fx     place of the field, in fields
	 */
	Mesh make(Field f, Field[] around, int level, Skin skin, int floor, int cut, int what, int fx, int fz) {
		if (cut < Field.UP - 1) {
			f = cut(f, cut);
			around = around.clone();
			for (int i = 0; i < around.length; i++) if (around[i] != null) around[i] = cut(around[i], cut);
		}
		this.skin = skin;
		fine = level == 0 && (what & FINE) != 0 && around.length == 8;
		leafy = false;
		inner = false;
		Field whole = f;
		if (fine) {
			// what does not fill its block is drawn from its model and hides nothing
			f = cubes(f);
			around = around.clone();
			for (int i = 0; i < 8; i++) if (around[i] != null) around[i] = cubes(around[i]);
			spread(f, around);
		}
		low = Integer.MAX_VALUE;
		high = Integer.MIN_VALUE;
		Mesh m = new Mesh();
		int skirt = 2 << level;
		for (int wet = 0; wet < 2; wet++) {
			count = 0;
			for (int i = 0; i < 6; i++) {
				int side = ORDER[i];
				if (side >= NORTH) sides(f, around[side - NORTH], side, wet, skirt);
				else if (side == UP || wet == 0) flat(f, wet, side == UP, floor * 2);
				if (wet == 0) m.ends[i] = count / INTS;
			}
			int[] made = Arrays.copyOf(out, count);
			if (wet == 0) m.solid = made;
			else m.water = made;
		}
		count = 0;
		m.model = NOTHING;
		int[] leaves = NOTHING;
		if (leafy) {
			holed = HOLED;
			for (int side : ORDER) {
				if (side >= NORTH) sides(f, around[side - NORTH], side, LEAFY, skirt);
				else flat(f, LEAFY, side == UP, floor * 2);
			}
			holed = 0;
			leaves = Arrays.copyOf(out, count);
			count = 0;
		}
		if (level == 0 && (what & (PLANTS | SHAPES)) != 0) {
			if (fine) {
				for (int things = PLANTS; things <= SHAPES; things <<= 1) {
					if ((what & things) != 0) models(whole, f, fx << Field.BITS, fz << Field.BITS, things);
					if (things == PLANTS) m.modelPlants = count / MODEL_INTS;
				}
				m.model = Arrays.copyOf(out, count);
				count = 0;
			} else {
				for (int things = PLANTS; things <= SHAPES; things <<= 1) {
					if ((what & things) != 0) {
						thin(f, true, things);
						thin(f, false, things);
					}
					if (things == PLANTS) m.plants = count / INTS;
				}
			}
		}
		m.thin = leafy ? leaves : count == 0 ? NOTHING : Arrays.copyOf(out, count);
		low >>= 1;
		high = high + 1 >> 1;
		m.low = low;
		m.high = high;
		m.heights = new short[N * N];
		for (int i = 0; i < N * N; i++) m.heights[i] = (short) whole.height(i % N, i / N, Short.MIN_VALUE);
		if (fine) Arrays.fill(runs, null);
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

	/** Everything that does not fill its block becomes something one sees past; leaves with holes are marked. */
	private Field cubes(Field f) {
		long[] r = null;
		for (int k = 0; k < f.runs.length; k++) {
			long run = f.runs[k];
			int kind = Field.kind(run);
			if (kind == Field.THIN || kind == Field.WATER) continue;
			int form = skin.form(Field.matter(run));
			if ((form & (SHAPED | HOLES)) == 0) continue;
			if (r == null) r = f.runs.clone();
			if ((form & HOLES) != 0) {
				r[k] = run | LEAVES;
				leafy = true;
				inner |= (form & INNER) != 0;
			} else r[k] = Field.kind(run, Field.THIN);
		}
		return r == null ? f : new Field(f.start, r);
	}

	private void spread(Field f, Field[] around) {
		for (int z = -1; z <= N; z++) {
			for (int x = -1; x <= N; x++) {
				int h = x < 0 ? 0 : x < N ? 1 : 2, v = z < 0 ? 0 : z < N ? 1 : 2, i = (z + 1) * E + x + 1;
				Field o = h == 1 && v == 1 ? f : h == 1 ? around[v == 0 ? 0 : 1] : v == 1 ? around[h == 0 ? 2 : 3] : around[4 + (v == 0 ? 0 : 2) + (h == 0 ? 0 : 1)];
				if (o == null) {
					runs[i] = null;
					continue;
				}
				int c = (z & N - 1) * N + (x & N - 1);
				runs[i] = o.runs;
				first[i] = o.start[c];
				last[i] = o.start[c + 1];
			}
		}
	}

	private static boolean water(long run) {
		return Field.kind(run) == Field.WATER;
	}

	private static boolean thin(long run) {
		return Field.kind(run) == Field.THIN;
	}

	/** {@link #GROUND}, {@link #WET} or {@link #LEAFY}; -1 for what is thin. */
	private static int layer(long run) {
		int kind = Field.kind(run);
		return kind == Field.THIN ? -1 : kind == Field.WATER ? WET : (run & LEAVES) != 0 ? LEAFY : GROUND;
	}

	/** Whether a run hides the sides of that layer it touches. */
	private boolean hides(long run, int layer) {
		int l = layer(run);
		return l == GROUND || l >= 0 && l == layer && (l != LEAFY || !inner);
	}

	private static int look(long run) {
		return Field.matter(run) | Field.kind(run) << 24;
	}

	// ---------------------------------------------------------------- light and shade

	/** One corner: how many of the blocks around it take light away (0 to 3), light of lamps and of the sky. */
	private static long corner(int dark, int lamp, int sky) {
		return dark | lamp << 2 | sky << 6;
	}

	/** All four corners the same: the light of a run. */
	private static long even(long run) {
		return corner(0, Field.lamp(run), Field.sky(run)) * 0x40100401L;
	}

	/** Nothing changes along the quad: the first corner is like the second, the third like the fourth. */
	private static boolean steady(long mark) {
		return ((mark ^ mark >>> 10) & 0x3ff003ffL) == 0;
	}

	/** Nothing changes across it. */
	private static boolean level(long mark) {
		return ((mark ^ mark >>> 20) & 0xfffffL) == 0;
	}

	/** Light at a block that is not part of a cube (lamps, sky from bit 4), -1 if a cube stands there. Column of the wide field. */
	private int light(int i, int y) {
		long[] r = runs[i];
		if (r == null) return 15 << 4;
		long run = 0L;
		for (int k = first[i]; k < last[i]; k++) {
			run = r[k];
			int top = Field.top(run);
			if (y >= top) break;
			if (y < Field.bottom(run)) continue;
			if (thin(run) || water(run)) break;
			if (y == top - 1 && (run & Field.LOWER) != 0 || y == Field.bottom(run) && (run & Field.RAISED) != 0) break;
			if ((skin.form(Field.matter(run)) & DIMS) == 0) break;
			return -1;
		}
		if (run == 0L) return 15 << 4;
		// it gets darker with every block of water
		return water(run) && y < Field.top(run) ? Field.lamp(run) | Math.max(0, Field.sky(run) - (Field.top(run) - y)) << 4 : Field.lamp(run) | Field.sky(run) << 4;
	}

	private static long mix(int own, int a, int b, int c) {
		int dark = (a < 0 ? 1 : 0) + (b < 0 ? 1 : 0);
		if (dark == 2) c = -1;
		if (c < 0) dark++;
		if (a < 0) a = own;
		if (b < 0) b = own;
		if (c < 0) c = own;
		// in the shade of a wall there may be no light at all: then it is the own
		if (a >> 4 == 0) a = a & 15 | own & 240;
		if (b >> 4 == 0) b = b & 15 | own & 240;
		if (c >> 4 == 0) c = c & 15 | own & 240;
		return corner(dark, (own & 15) + (a & 15) + (b & 15) + (c & 15) + 2 >> 2, (own >> 4) + (a >> 4) + (b >> 4) + (c >> 4) + 2 >> 2);
	}

	/**
	 * The corners of a side.
	 *
	 * @param i the column in front of it, {@code y} the block in front of it
	 * @param u one step along the quad, {@code v} one across it: a column, or 0 for one block up
	 */
	private long corners(int i, int y, int u, int v, int own) {
		int here = light(i, y);
		if (here >= 0) own = here;
		int vy = v == 0 ? 1 : 0;
		int l = light(i - u, y), r = light(i + u, y), d = light(i - v, y - vy), t = light(i + v, y + vy);
		if (l == own && r == own && d == own && t == own) {
			int a = light(i - u - v, y - vy), b = light(i + u - v, y - vy), c = light(i - u + v, y + vy), e = light(i + u + v, y + vy);
			if (a == own && b == own && c == own && e == own) return corner(0, own & 15, own >> 4) * 0x40100401L;
			return mix(own, l, d, a) | mix(own, r, d, b) << 10 | mix(own, l, t, c) << 20 | mix(own, r, t, e) << 30;
		}
		return mix(own, l, d, l < 0 && d < 0 ? -1 : light(i - u - v, y - vy)) | mix(own, r, d, r < 0 && d < 0 ? -1 : light(i + u - v, y - vy)) << 10
				| mix(own, l, t, l < 0 && t < 0 ? -1 : light(i - u + v, y + vy)) << 20 | mix(own, r, t, r < 0 && t < 0 ? -1 : light(i + u + v, y + vy)) << 30;
	}

	/** Between two blocks of leaves. */
	private static final long INSIDE = corner(3, 0, 11) * 0x40100401L;

	private static int own(long run) {
		return Field.lamp(run) | Field.sky(run) << 4;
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
					if (!thin(run)) continue;
					int form = skin.form(Field.matter(run));
					if ((form & THIN) != 0 && (what & ((form & PLANT) != 0 ? PLANTS : SHAPES)) != 0) fresh(along, Field.bottom2(run), Field.top2(run), look(run), even(run));
				}
				grow(along, line, alongX ? ACROSS_Z : ACROSS_X);
			}
			fresh = 0;
			grow(N, line, alongX ? ACROSS_Z : ACROSS_X);
		}
	}

	/** Quads of one model on their way into the mesh. */
	private final class Piece implements Models.To {
		int x, y, z, i, tint, light, from;
		boolean plant;

		@Override
		public boolean hidden(int side) {
			return switch (side) {
				case DOWN -> Shell.this.light(i, y - 1) < 0;
				case UP -> Shell.this.light(i, y + 1) < 0;
				case NORTH -> Shell.this.light(i - E, y) < 0;
				case SOUTH -> Shell.this.light(i + E, y) < 0;
				case WEST -> Shell.this.light(i - 1, y) < 0;
				default -> Shell.this.light(i + 1, y) < 0;
			};
		}

		@Override
		public void quad(float[] at, int[] uv, boolean tinted, float shade, float nx, float ny, float nz) {
			// both sides of a leaf of grass are drawn at once
			if (plant && twin(at)) return;
			if (count + MODEL_INTS > out.length) out = Arrays.copyOf(out, out.length * 2);
			int c = tinted ? tint : 0xffffff, s = Math.round(shade * 256f);
			int rgb = (c >> 16 & 255) * s >> 8 | ((c >> 8 & 255) * s >> 8) << 8 | ((c & 255) * s >> 8) << 16 | 0xff000000;
			int side = Math.abs(ny) > 0.7f ? ny > 0 ? UP : DOWN : Math.abs(nz) > 0.71f ? nz > 0 ? SOUTH : NORTH : Math.abs(nx) > 0.71f ? nx > 0 ? EAST : WEST : ACROSS_Z;
			int bits = light | side << 8 | (plant ? 1 << 11 : 0);
			for (int v = 0; v < 4; v++) {
				out[count++] = Float.floatToRawIntBits((uv[v] & 0xffff) / 65536f);
				out[count++] = Float.floatToRawIntBits((uv[v] >>> 16) / 65536f);
				out[count++] = Math.round((x + at[v * 3]) * 256f) & 0xffff | Math.round((z + at[v * 3 + 2]) * 256f) << 16;
				out[count++] = Math.round((y + at[v * 3 + 1]) * 32f) & 0xffff | bits << 16;
				out[count++] = rgb;
			}
		}

		/** Whether the same quad has been drawn already, seen from the other side. */
		private boolean twin(float[] at) {
			int px = 0, pz = 0;
			for (int v = 0; v < 4; v++) {
				px += Math.round((x + at[v * 3]) * 256f);
				pz += Math.round((z + at[v * 3 + 2]) * 256f);
			}
			for (int q = from; q < count; q += MODEL_INTS) {
				int sx = 0, sz = 0, same = 0;
				for (int v = 0; v < 4; v++) {
					int p = out[q + v * 5 + 2];
					sx += (short) p;
					sz += p >> 16;
					for (int w = 0; w < 4; w++) if (Math.abs((short) p - Math.round((x + at[w * 3]) * 256f)) < 2 && Math.abs((p >> 16) - Math.round((z + at[w * 3 + 2]) * 256f)) < 2) same |= 1 << v;
				}
				if (Math.abs(sx - px) < 8 && Math.abs(sz - pz) < 8 && same == 15) return true;
			}
			return false;
		}
	}

	private final Piece piece = new Piece();

	private void models(Field whole, Field cubes, int bx, int bz, int what) {
		Piece p = piece;
		for (int z = 0; z < N; z++) {
			for (int x = 0; x < N; x++) {
				int c = z * N + x;
				for (int k = whole.start[c]; k < whole.start[c + 1]; k++) {
					if (!thin(cubes.runs[k])) continue;
					long run = whole.runs[k];
					int m = Field.matter(run), form = skin.form(m);
					if ((what & ((form & PLANT) != 0 ? PLANTS : SHAPES)) == 0) continue;
					p.x = x;
					p.z = z;
					p.i = (z + 1) * E + x + 1;
					p.tint = skin.tint(m);
					p.light = Field.lamp(run) | Field.sky(run) << 4;
					p.plant = (form & PLANT) != 0;
					for (int y = Field.bottom(run); y < Field.top(run); y++) {
						p.y = y;
						p.from = count;
						if (!skin.model(m, bx + x, y, bz + z, p)) break;
						low = Math.min(low, y * 2);
						high = Math.max(high, y * 2 + 2);
					}
				}
			}
		}
	}

	// ---------------------------------------------------------------- upright

	private void sides(Field f, Field beside, int side, int layer, int skirt) {
		boolean alongX = side == NORTH || side == SOUTH;
		int step = side == NORTH ? -N : side == SOUTH ? N : side == WEST ? -1 : 1;
		int front = side == NORTH ? -E : side == SOUTH ? E : side == WEST ? -1 : 1, u = alongX ? 1 : E;
		for (int line = 0; line < N; line++) {
			boolean border = line == ((side & 1) == 0 ? 0 : N - 1);
			open = 0;
			for (int along = 0; along < N; along++) {
				int i = alongX ? line * N + along : along * N + line;
				fresh = 0;
				int a = f.start[i], b = f.start[i + 1];
				if (a < b) {
					shadeAt = !fine || layer == WET ? -1 : (alongX ? (line + 1) * E + along + 1 : (along + 1) * E + line + 1) + front;
					shadeStep = u;
					if (shadeAt >= 0) {
						beyondAt = border ? -1 : shadeAt + front;
						behindAt = shadeAt - 2 * front;
					}
					Field o = border ? beside : f;
					int j = border ? i - step * (N - 1) : i + step;
					if (o == null) for (int k = a; k < b; k++) {
						if (layer(f.runs[k]) == layer) shown(along, Field.bottom2(f.runs[k]), Field.top2(f.runs[k]), f.runs[k]);
					}
					else shown(f, a, b, o, o.start[j], o.start[j + 1], along, layer, border && layer == GROUND ? skirt : 0);
				}
				grow(along, line, side);
			}
			fresh = 0;
			grow(N, line, side);
		}
	}

	/** The column in front of the one whose sides are looked at, -1 without shades; one step along the side. */
	private int shadeAt, shadeStep;

	/** The parts of a column's sides that the column next to it leaves open. */
	private void shown(Field f, int a, int b, Field o, int c, int d, int along, int layer, int skirt) {
		for (int k = a; k < b; k++) {
			long run = f.runs[k];
			if (layer(run) != layer) continue;
			int top = Field.top2(run), bottom = Field.bottom2(run);
			while (c < d && Field.bottom2(o.runs[c]) >= top) c++;
			for (int e = c; e < d && top > bottom; e++) {
				long other = o.runs[e];
				if (!hides(other, layer)) continue;
				int t = Field.top2(other), u = Field.bottom2(other);
				if (t <= bottom) break;
				int low = Math.max(bottom, Math.max(u, t - skirt));
				if (layer == LEAFY && shadeAt >= 0 && layer(other) == LEAFY) between(along, Math.max(bottom, u), Math.min(t, top), run);
				if (shadeAt < 0) {
					if (low < top) fresh(along, low, top, look(run), even(run));
				} else {
					if (t < top) shown(along, t, top, run);
					// what reaches a little below the ground beyond the border is hardly ever seen
					if (low < Math.min(t, top)) fresh(along, low, Math.min(t, top), look(run), even(run));
				}
				top = Math.min(top, u);
			}
			if (top > bottom) shown(along, bottom, top, run);
		}
	}

	/** Sides that touch other leaves: seen through one block of these, or the last ones of the crown (as in the near world). */
	private void between(int along, int bottom, int top, long run) {
		int begin = -1;
		for (int y = bottom; y < top; y += 2 - (y & 1)) {
			boolean seen = beyondAt >= 0 && !leaf(beyondAt, y >> 1) || behindAt >= 0 && !leaf(behindAt, y >> 1);
			if (seen && begin < 0) begin = y;
			if (!seen && begin >= 0) {
				fresh(along, begin, y, look(run), INSIDE);
				begin = -1;
			}
		}
		if (begin >= 0) fresh(along, begin, top, look(run), INSIDE);
	}

	private boolean leaf(int i, int y) {
		long[] r = runs[i];
		if (r == null) return false;
		for (int k = first[i]; k < last[i]; k++) {
			if (y >= Field.top(r[k])) return false;
			if (y >= Field.bottom(r[k])) return layer(r[k]) == LEAFY;
		}
		return false;
	}

	/** A part of a side: with shades block by block, as far as they differ. */
	private void shown(int along, int bottom, int top, long run) {
		if (shadeAt < 0) {
			fresh(along, bottom, top, look(run), even(run));
			return;
		}
		int own = own(run), begin = bottom;
		long before = 0L;
		for (int y = bottom >> 1; y * 2 < top; y++) {
			long m = corners(shadeAt, y, shadeStep, 0, own);
			int at = Math.max(bottom, y * 2);
			if (at > bottom && (m != before || !level(m))) {
				fresh(along, begin, at, look(run), before);
				begin = at;
			}
			before = m;
		}
		fresh(along, begin, top, look(run), before);
	}

	private void fresh(int along, int bottom, int top, int l, long m) {
		if (bottom >= top) return;
		if (fresh == from2.length) {
			int n = fresh * 2;
			from2 = Arrays.copyOf(from2, n);
			y02 = Arrays.copyOf(y02, n);
			y12 = Arrays.copyOf(y12, n);
			look2 = Arrays.copyOf(look2, n);
			mark2 = Arrays.copyOf(mark2, n);
			from = Arrays.copyOf(from, n);
			y0 = Arrays.copyOf(y0, n);
			y1 = Arrays.copyOf(y1, n);
			look = Arrays.copyOf(look, n);
			mark = Arrays.copyOf(mark, n);
		}
		from2[fresh] = along;
		y02[fresh] = bottom;
		y12[fresh] = top;
		look2[fresh] = l;
		mark2[fresh++] = m;
	}

	/** What goes on in this column goes on; the rest is done. */
	private void grow(int along, int line, int side) {
		for (int i = 0; i < open; i++) {
			boolean on = false;
			if (steady(mark[i])) {
				for (int j = 0; j < fresh; j++) {
					if (y02[j] == y0[i] && y12[j] == y1[i] && look2[j] == look[i] && mark2[j] == mark[i]) {
						from2[j] = Math.min(from2[j], from[i]);
						on = true;
						break;
					}
				}
			}
			if (!on) upright(from[i], along, y0[i], y1[i], line, side, look[i], mark[i]);
		}
		turn();
	}

	/** The fresh pieces are the open ones now. */
	private void turn() {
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
		long[] m = mark;
		mark = mark2;
		mark2 = m;
		open = fresh;
	}

	private void upright(int a, int b, int bottom, int top, int line, int side, int l, long m) {
		skin(l, side);
		c0 = (int) (m >>> 20);
		c1 = (int) m;
		c2 = (int) (m >>> 10);
		c3 = (int) (m >>> 30);
		switch (side) {
			case SOUTH -> quad(a, top, line + 1, a, bottom, line + 1, b, bottom, line + 1, b, top, line + 1);
			case NORTH -> {
				swap();
				quad(b, top, line, b, bottom, line, a, bottom, line, a, top, line);
			}
			case ACROSS_Z -> {
				half = 0x8000;
				quad(a, top, line, a, bottom, line, b, bottom, line, b, top, line);
				half = 0;
			}
			case ACROSS_X -> {
				half = 0x4000;
				swap();
				quad(line, top, b, line, bottom, b, line, bottom, a, line, top, a);
				half = 0;
			}
			case EAST -> {
				swap();
				quad(line + 1, top, b, line + 1, bottom, b, line + 1, bottom, a, line + 1, top, a);
			}
			default -> quad(line, top, a, line, bottom, a, line, bottom, b, line, top, b);
		}
		low = Math.min(low, bottom);
		high = Math.max(high, top);
	}

	/** The quad begins at its other end. */
	private void swap() {
		int t = c0;
		c0 = c3;
		c3 = t;
		t = c1;
		c1 = c2;
		c2 = t;
	}

	// ---------------------------------------------------------------- lying

	private void flat(Field f, int layer, boolean up, int floor) {
		strips = 0;
		Arrays.fill(head, -1);
		for (int z = 0; z <= N; z++) {
			strips2 = 0;
			Arrays.fill(head2, -1);
			if (z < N) row(f, z, layer, up, floor);
			// what goes on in this row goes on
			for (int i = 0; i < strips; i++) {
				boolean on = false;
				if (level(sm[i])) {
					for (int j = head2[sx0[i]]; j >= 0; j = next2[j]) {
						if (tx1[j] == sx1[i] && ty[j] == sy[i] && tl[j] == sl[i] && tm[j] == sm[i]) {
							tz[j] = sz[i];
							on = true;
							break;
						}
					}
				}
				if (!on) lying(sx0[i], sx1[i], sz[i], z, sy[i], sl[i], up, sm[i]);
			}
			int[] t;
			t = sx0; sx0 = tx0; tx0 = t;
			t = sx1; sx1 = tx1; tx1 = t;
			t = sz; sz = tz; tz = t;
			t = sy; sy = ty; ty = t;
			t = sl; sl = tl; tl = t;
			t = next; next = next2; next2 = t;
			t = head; head = head2; head2 = t;
			long[] m = sm; sm = tm; tm = m;
			strips = strips2;
		}
	}

	private void row(Field f, int z, int layer, boolean up, int floor) {
		open = 0;
		for (int x = 0; x <= N; x++) {
			fresh = 0;
			if (x < N) {
				int a = f.start[z * N + x], b = f.start[z * N + x + 1];
				for (int k = a; k < b; k++) {
					long run = f.runs[k];
					if (layer(run) != layer) continue;
					if (layer == LEAFY) {
						// where one block of leaves lies on another; it is dark there
						int b0 = Field.bottom(run) + 1, t0 = Field.top(run) - 1;
						for (int y = b0; y <= t0; y++) if (inner || y == b0 || y == t0) fresh(x, y * 2, y * 2 + 1, look(run), INSIDE);
					}
					int y;
					if (up) {
						y = Field.top2(run);
						if (k > a && Field.bottom2(f.runs[k - 1]) == y && hides(f.runs[k - 1], layer)) continue;
					} else {
						y = Field.bottom2(run);
						if (y <= floor || k + 1 < b && Field.top2(f.runs[k + 1]) == y && hides(f.runs[k + 1], layer)) continue;
					}
					fresh(x, y, y + 1, look(run), fine && layer != WET && (y & 1) == 0 ? corners((z + 1) * E + x + 1, up ? y >> 1 : (y >> 1) - 1, 1, E, own(run)) : even(run));
				}
			}
			for (int i = 0; i < open; i++) {
				boolean on = false;
				if (steady(mark[i])) {
					for (int j = 0; j < fresh; j++) {
						if (y02[j] == y0[i] && look2[j] == look[i] && mark2[j] == mark[i]) {
							from2[j] = from[i];
							on = true;
							break;
						}
					}
				}
				if (!on) strip(from[i], x, z, y0[i], look[i], mark[i]);
			}
			turn();
		}
	}

	private void strip(int x0, int x1, int z, int y, int l, long m) {
		if (strips2 == tx0.length) {
			int n = strips2 * 2;
			tx0 = Arrays.copyOf(tx0, n);
			tx1 = Arrays.copyOf(tx1, n);
			tz = Arrays.copyOf(tz, n);
			ty = Arrays.copyOf(ty, n);
			tl = Arrays.copyOf(tl, n);
			tm = Arrays.copyOf(tm, n);
			next2 = Arrays.copyOf(next2, n);
			sx0 = Arrays.copyOf(sx0, n);
			sx1 = Arrays.copyOf(sx1, n);
			sz = Arrays.copyOf(sz, n);
			sy = Arrays.copyOf(sy, n);
			sl = Arrays.copyOf(sl, n);
			sm = Arrays.copyOf(sm, n);
			next = Arrays.copyOf(next, n);
		}
		int i = strips2++;
		tx0[i] = x0;
		tx1[i] = x1;
		tz[i] = z;
		ty[i] = y;
		tl[i] = l;
		tm[i] = m;
		next2[i] = head2[x0];
		head2[x0] = i;
	}

	private void lying(int x0, int x1, int z0, int z1, int y, int l, boolean up, long m) {
		skin(l, up ? UP : DOWN);
		c0 = (int) m;
		c1 = (int) (m >>> 20);
		c2 = (int) (m >>> 30);
		c3 = (int) (m >>> 10);
		if (up) quad(x0, y, z0, x0, y, z1, x1, y, z1, x1, y, z0);
		else {
			swap();
			quad(x1, y, z0, x1, y, z1, x0, y, z1, x0, y, z0);
		}
		low = Math.min(low, y);
		high = Math.max(high, y);
	}

	// ---------------------------------------------------------------- vertices

	private int second, colour, half, holed;
	/** Light and shade of the four corners of the next quad. */
	private int c0, c1, c2, c3;
	/** What is left of the light in a corner with so many blocks around it: like the game, a fifth less for each. */
	private static final int[] SHADE = {255, 204, 153, 102};

	private void skin(int look, int side) {
		int rgb = look & 0xffffff, texture = 0, plant = side >= ACROSS_Z && skin.plant(rgb) ? 1 << 13 : 0;
		if (skin != null) {
			long s = skin.skin(rgb, side | holed);
			texture = (int) (s >>> 32) & 0xffff;
			rgb = (int) s & 0xffffff;
		}
		second = texture | (side | (look >>> 24) << 11 | plant) << 16;
		colour = (rgb & 255) << 16 | rgb & 0xff00 | rgb >> 16;
	}

	private void quad(int xa, int ya, int za, int xb, int yb, int zb, int xc, int yc, int zc, int xd, int yd, int zd) {
		if (count + INTS > out.length) out = Arrays.copyOf(out, out.length * 2);
		vertex(xa, ya, za, c0);
		vertex(xb, yb, zb, c1);
		vertex(xc, yc, zc, c2);
		vertex(xd, yd, zd, c3);
	}

	private void vertex(int x, int y, int z, int corner) {
		out[count++] = x | z << 7 | half | y << 16;
		out[count++] = second | (corner >> 2 & 255) << 19;
		out[count++] = colour | SHADE[corner & 3] << 24;
	}
}
