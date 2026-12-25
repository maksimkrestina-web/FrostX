package dev.nitrogenium.mesh;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A block for the far world, where everything is a plain cube: what its real model shows from above, from below and from
 * two sides, as four small pictures. Made once for each block state on the main thread, read by any.
 */
public final class Swatch {
	public static final int SIZE = 16;
	/** Above, below, seen along x, seen along z. */
	public static final int VIEWS = 4;
	/** Sizes of each picture. */
	public static final int MIPS = 5;

	private static final Map<BlockState, Swatch> KNOWN = new ConcurrentHashMap<>();
	/** What is asked for; true for things one can see past. */
	private static final Map<BlockState, Boolean> WANTED = new ConcurrentHashMap<>();
	private static int count, generation = -1;

	/** Number among all of now. */
	public final int number;
	/**
	 * For each view 16 by 16 of 0xAARRGGBB and the same in half, quarter... size, as the game shrinks its textures; the first
	 * part says how much of it takes the colour of the biome, for thin things whether there is anything. Null once it has been
	 * taken.
	 */
	public int[][][] pictures;
	/** Average light of a view: its own colour, then what takes the biome's. */
	private final float[][] light = new float[VIEWS][6];

	/** Of thin things: takes the biome's colour as a whole; how much of the ground it covers, of 256. */
	public final boolean tinted;
	public final int hides;
	/** Leaves one can see through: the picture from below says where, as with thin things. */
	public final boolean holes;

	private Swatch(int number, int[][][] pictures, boolean thin, boolean tinted, boolean holes) {
		this.number = number;
		this.pictures = pictures;
		this.tinted = tinted;
		this.holes = holes;
		if (thin) {
			int full = 0;
			for (int v = 0; v < VIEWS; v++) {
				float[] l = new float[3];
				int n = 0;
				for (int p : pictures[v][0]) {
					if (p >>> 24 < 128) continue;
					n++;
					for (int c = 0; c < 3; c++) l[c] += TopView.light(p >> 16 - c * 8 & 255);
				}
				for (int c = 0; c < 3; c++) light[v][tinted ? c + 3 : c] = l[c] / Math.max(1, n);
				if (v >= 2) full = Math.max(full, n);
			}
			hides = full * 110 / (SIZE * SIZE);
			return;
		}
		hides = 0;
		for (int v = 0; v < VIEWS; v++) {
			if (holes && v == 1) {
				System.arraycopy(light[0], 0, light[1], 0, 6);
				continue;
			}
			for (int p : pictures[v][0]) {
				float t = (p >>> 24) / 255f;
				for (int c = 0; c < 3; c++) {
					float l = TopView.light(p >> 16 - c * 8 & 255) / (SIZE * SIZE);
					light[v][c] += l * (1f - t);
					light[v][c + 3] += l * t;
				}
			}
		}
	}

	/** 0xRRGGBB on average. */
	public int colour(int view, int tint) {
		float[] l = light[view];
		int out = 0;
		for (int c = 0; c < 3; c++) out = out << 8 | Math.min(255, (int) (Math.sqrt(l[c] + l[c + 3] * TopView.light(tint >> 16 - c * 8 & 255)) * 255 + 0.5));
		return out;
	}

	/** Any thread. Null if the main thread has to look at it first; it will. */
	public static Swatch of(BlockState s, boolean thin) {
		Swatch w = KNOWN.get(s);
		if (w == null) WANTED.put(s, thin);
		return w;
	}

	/** Another one: textures or models have changed, all numbers are new. */
	public static int generation() {
		return generation;
	}

	/** Main thread: looks at blocks somebody asked for, for about that long; each goes to {@code to}. */
	public static void work(ClientLevel level, long nanos, java.util.function.Consumer<Swatch> to) {
		if (!TopView.ready(level)) return;
		if (generation != TopView.generation()) {
			generation = TopView.generation();
			KNOWN.clear();
			count = 0;
		}
		if (WANTED.isEmpty()) return;
		long end = System.nanoTime() + nanos;
		for (var i = WANTED.entrySet().iterator(); i.hasNext() && System.nanoTime() < end; ) {
			var e0 = i.next();
			BlockState s = e0.getKey();
			boolean thin = e0.getValue();
			int[][][] p;
			TINTED[0] = false;
			SEEN_THROUGH[0] = false;
			try {
				p = make(TopView.looks(), s, thin);
			} catch (RuntimeException e) {
				p = null;
			}
			Swatch w = new Swatch(count++, p == null ? plain(level, s, thin) : p, thin, TINTED[0], SEEN_THROUGH[0]);
			to.accept(w);
			KNOWN.put(s, w);
			i.remove();
		}
	}

	/** Models only another mod understands, chests and the like: the colour of the game's paper map. */
	private static int[][][] plain(ClientLevel level, BlockState s, boolean thin) {
		int c;
		try {
			c = s.getMapColor(level, BlockPos.ZERO).col;
		} catch (RuntimeException e) {
			c = 0;
		}
		int[][][] out = new int[VIEWS][MIPS][];
		for (int[][] v : out) {
			for (int m = 0; m < MIPS; m++) {
				v[m] = new int[(SIZE >> m) * (SIZE >> m)];
				if (!thin) Arrays.fill(v[m], c == 0 ? 0x808080 : c & 0xffffff);
			}
		}
		return out;
	}

	private static final boolean[] TINTED = new boolean[1], SEEN_THROUGH = new boolean[1];

	private static int[][][] make(Looks looks, BlockState s, boolean thin) {
		Look l = looks.fresh(s);
		if (l.pieces != null) l.parts = new Part[][]{looks.parts(l, 42L)};
		int[][][] out = new int[VIEWS][][];
		if (l.liquid != 0 && (l.parts == null || l.parts.length == 0 || l.parts[0].length == 0)) {
			int[][] one = new int[MIPS][];
			SpriteContents c = looks.still[l.liquid].contents();
			for (int m = 0; m < MIPS; m++) {
				int n = SIZE >> m;
				one[m] = new int[n * n];
				for (int i = 0; i < n * n; i++) one[m][i] = pixel(c, (i % n + 0.5f) / n, (i / n + 0.5f) / n, n) & 0xffffff | (l.liquid == 1 ? 0xff000000 : 0);
			}
			Arrays.fill(out, one);
			return out;
		}
		if (l.parts == null || l.parts.length == 0 || l.parts[0].length == 0) return null;
		int count = 0;
		for (Part p : l.parts[0]) for (Side[] side : p.sides) count += side.length;
		Side[] all = new Side[count];
		count = 0;
		for (Part p : l.parts[0]) for (Side[] side : p.sides) for (Side q : side) all[count++] = q;
		boolean any = false;
		// leaves the game draws without holes show the colour that lies hidden in them
		boolean whole = l.leaves && l.layer == 0;
		if (thin) for (Side q : all) TINTED[0] |= q.tint >= 0;
		for (int v = 0; v < VIEWS; v++) any |= (out[v] = views(all, v, thin, thin, whole, !(s.getBlock() instanceof HalfTransparentBlock))) != null;
		if (!any) return null;
		if (l.leaves && !whole && !thin && out[0] != null) {
			for (Side q : all) TINTED[0] |= q.tint >= 0;
			SEEN_THROUGH[0] = true;
			out[1] = views(all, 0, true, false, false, true);
		}
		for (int v = 0; v < VIEWS; v++) if (out[v] == null) out[v] = out[v == 0 ? out[2] != null ? 2 : 3 : out[0] != null ? 0 : v ^ 1];
		return out;
	}

	private static int[][] views(Side[] all, int view, boolean thin, boolean both, boolean whole, boolean cut) {
		int[][] out = new int[MIPS][];
		for (int m = 0; m < MIPS; m++) if ((out[m] = view(all, view, thin, both, whole, cut, SIZE >> m)) == null) return m == 0 ? null : fewer(out, m);
		return out;
	}

	/** A small picture came out empty: averages take its place. */
	private static int[][] fewer(int[][] out, int from) {
		for (int m = from; m < MIPS; m++) {
			int n = SIZE >> m, k = n * 2;
			out[m] = new int[n * n];
			for (int i = 0; i < n * n; i++) {
				int at = i / n * 2 * k + i % n * 2, c = 0;
				for (int s = 0; s < 32; s += 8) c |= (out[m - 1][at] >>> s & 255) + (out[m - 1][at + 1] >>> s & 255) + (out[m - 1][at + k] >>> s & 255) + (out[m - 1][at + k + 1] >>> s & 255) + 2 >> 2 << s;
				out[m][i] = c;
			}
		}
		return out;
	}

	/** Null if nothing can be seen from there. {@code thin}: says where there is something; {@code both}: sides that look away count too; {@code whole}: holes are drawn too; {@code cut}: there or not, nothing in between; {@code SIZE}: points each way. */
	private static int[] view(Side[] all, int view, boolean thin, boolean both, boolean whole, boolean cut, int SIZE) {
		int[] out = new int[SIZE * SIZE], order = new int[all.length];
		float[] depth = new float[all.length], at = new float[3], uv = new float[all.length * 2], sum = new float[6];
		boolean[] hole = new boolean[SIZE * SIZE];
		int holes = 0;
		float[] m = new float[3];
		for (int j = 0; j < SIZE; j++) {
			for (int i = 0; i < SIZE; i++) {
				int n = 0;
				for (int q = 0; q < all.length; q++) {
					Side s = all[q];
					float n0 = view == 0 ? s.ny : view == 1 ? -s.ny : view == 2 ? s.nx : s.nz;
					if ((both ? Math.abs(n0) : n0) < 0.01f || !hit(s, view, (i + 0.5f) / SIZE, (j + 0.5f) / SIZE, at)) continue;
					int k = n++;
					while (k > 0 && depth[order[k - 1]] <= at[0]) order[k] = order[--k];
					order[k] = q;
					depth[q] = at[0];
					uv[q * 2] = at[1];
					uv[q * 2 + 1] = at[2];
				}
				float left = 1f;
				Arrays.fill(m, 0f);
				float r = 0f, g = 0f, b = 0f, t = 0f;
				for (int k = 0; k < n && left > 0.05f; k++) {
					int q = order[k], p = pixel(uv[q * 2], uv[q * 2 + 1], SIZE);
					float a = whole ? 1f : (p >>> 24) / 255f;
					if (cut) a = a < 0.5f ? 0f : 1f;
					if (a < 0.1f) continue;
					a *= left;
					r += a * TopView.light(p >> 16 & 255);
					g += a * TopView.light(p >> 8 & 255);
					b += a * TopView.light(p & 255);
					if (all[q].tint >= 0) t += a;
					left -= a;
				}
				float c = 1f - left;
				if (c < 0.5f) {
					hole[j * SIZE + i] = true;
					holes++;
					continue;
				}
				sum[0] += r / c;
				sum[1] += g / c;
				sum[2] += b / c;
				sum[3] += t / c;
				out[j * SIZE + i] = colour(r / c, g / c, b / c, t / c);
			}
		}
		if (holes == SIZE * SIZE) return null;
		if (holes > 0) {
			// what one would see through: more of the same, in the shade
			float n = SIZE * SIZE - holes, dark = thin ? 1f : 0.2f;
			int fill = colour(sum[0] / n * dark, sum[1] / n * dark, sum[2] / n * dark, sum[3] / n);
			for (int i = 0; i < hole.length; i++) if (hole[i]) out[i] = fill;
		}
		if (thin) for (int i = 0; i < hole.length; i++) out[i] = out[i] & 0xffffff | (hole[i] ? 0 : 0xff000000);
		return out;
	}

	private static int colour(float r, float g, float b, float t) {
		return number(t * t) << 24 | number(r) << 16 | number(g) << 8 | number(b);
	}

	private static int number(float light) {
		return Math.min(255, (int) (Math.sqrt(Math.max(0f, light)) * 255f + 0.5f));
	}

	/** @param size points of a block's side in the picture that is made */
	private static int pixel(float u, float v, int size) {
		TextureAtlasSprite t = TopView.sprite(u, v);
		if (t == null) return 0;
		return pixel(t.contents(), (u - t.getU0()) / (t.getU1() - t.getU0()), (v - t.getV0()) / (t.getV1() - t.getV0()), size);
	}

	/** A point of the version of a texture that is the nearest to that size. */
	private static int pixel(SpriteContents c, float u, float v, int size) {
		NativeImage[] all = c.byMipLevel;
		int m = 0, w = c.width(), h = c.height();
		while (m + 1 < all.length && w > size && all[m + 1] != null) {
			m++;
			w >>= 1;
			h >>= 1;
		}
		return Ui.get(all[m], Math.clamp((int) (u * w), 0, Math.max(0, w - 1)), Math.clamp((int) (v * h), 0, Math.max(0, h - 1)));
	}

	/** Where a straight look into the block meets a quad: how near, and the place on the texture. */
	private static boolean hit(Side q, int view, float a, float b, float[] at) {
		return hit(q, view, q.xy0, q.z0, q.uv0, q.xy1, q.z1, q.uv1, q.xy2, q.z2, q.uv2, a, b, at)
				|| hit(q, view, q.xy0, q.z0, q.uv0, q.xy2, q.z2, q.uv2, q.xy3, q.z3, q.uv3, a, b, at);
	}

	private static float across(int view, int xy, int z) {
		return TopView.place(view == 2 ? z : xy);
	}

	private static float down(int view, int xy, int z) {
		return view < 2 ? TopView.place(z) : 1f - TopView.place(xy >>> 16);
	}

	private static float near(int view, int xy, int z) {
		return view == 0 ? TopView.place(xy >>> 16) : view == 1 ? -TopView.place(xy >>> 16) : view == 2 ? TopView.place(xy) : TopView.place(z);
	}

	private static boolean hit(Side q, int view, int xy0, int z0, int uv0, int xy1, int z1, int uv1, int xy2, int z2, int uv2, float x, float z, float[] at) {
		float ax = across(view, xy0, z0), az = down(view, xy0, z0), bx = across(view, xy1, z1) - ax, bz = down(view, xy1, z1) - az, cx = across(view, xy2, z2) - ax, cz = down(view, xy2, z2) - az;
		float d = bx * cz - bz * cx;
		if (Math.abs(d) < 1e-6f) return false;
		float px = x - ax, pz = z - az, b = (px * cz - pz * cx) / d, c = (bx * pz - bz * px) / d;
		if (b < 0f || c < 0f || b + c > 1f) return false;
		float a = 1f - b - c;
		at[0] = a * near(view, xy0, z0) + b * near(view, xy1, z1) + c * near(view, xy2, z2);
		at[1] = (a * (uv0 & 0xffff) + b * (uv1 & 0xffff) + c * (uv2 & 0xffff)) / 65536f;
		at[2] = (a * (uv0 >>> 16) + b * (uv1 >>> 16) + c * (uv2 >>> 16)) / 65536f;
		return true;
	}
}
