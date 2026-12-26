package dev.nitrogenium.film;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * Pictures to H.264 (constrained baseline), which every phone plays. Written for films that are made picture by picture: it does not
 * have to keep up with anything, and it runs without a program or a library of the system.
 * <p>
 * A picture is cut into bands that know nothing of each other, one for each thread. A block of 16 by 16 is predicted from its
 * neighbours or from the picture before, moved by quarters of a point; what is left goes through the transform of the standard.
 */
public final class Encoder {
	private static final int[] QUANT = {13107, 8066, 5243, 11916, 7490, 4660, 10082, 6554, 4194, 9362, 5825, 3647, 8192, 5243, 3355, 7282, 4559, 2893};
	private static final int[] SCALE = {10, 13, 16, 11, 14, 18, 13, 16, 20, 14, 18, 23, 16, 20, 25, 18, 23, 29};
	/** Which of the three numbers above belongs to a place of the small block. */
	private static final int[] KIND = {0, 1, 0, 1, 1, 2, 1, 2, 0, 1, 0, 1, 1, 2, 1, 2};
	private static final int[] ZIGZAG = {0, 1, 4, 8, 5, 2, 3, 6, 9, 12, 13, 10, 7, 11, 14, 15};
	/** Places of the sixteen small blocks in the order they are written. */
	private static final int[] BX = {0, 1, 0, 1, 2, 3, 2, 3, 0, 1, 0, 1, 2, 3, 2, 3}, BY = {0, 0, 1, 1, 0, 0, 1, 1, 2, 2, 3, 3, 2, 2, 3, 3};
	private static final int[] COLOUR_QP = {29, 30, 31, 32, 32, 33, 34, 34, 35, 35, 36, 36, 37, 37, 37, 38, 38, 38, 39, 39, 39, 39};
	private static final int[] CBP_ORDER = {0, 16, 1, 2, 4, 8, 32, 3, 5, 10, 12, 15, 47, 7, 11, 13, 14, 6, 9, 31, 35, 37, 42, 44, 33, 34, 36, 40, 39, 43, 45, 46, 17, 18, 20, 24, 19, 21, 26, 28, 23, 27, 29, 30, 22, 25, 38, 41};
	private static final int[] CBP_CODE = new int[48];

	static {
		for (int i = 0; i < 48; i++) CBP_CODE[CBP_ORDER[i]] = i;
	}

	public final int width, height, rate;
	private final int mw, mh, lw, cw;
	/** Picture to write, the one before as a player sees it, the one being made. */
	private byte[][] now, seen, made;
	/** Per block of 16: how it moved, and whether it came from the picture before; for small blocks how many numbers they have. */
	private final int[] mx, my, wasX, wasY;
	private final boolean[] moved;
	private final byte[][] count = new byte[3][];
	private final Band[] bands;
	private final ExecutorService threads;
	private final double bitsWanted;
	private int number, id, qp;
	private double owed;
	private final int every;

	/**
	 * @param rate    pictures a second
	 * @param quality 0 (small) to 1 (hardly any loss)
	 */
	public Encoder(int width, int height, int rate, double quality, ExecutorService threads, int parts) {
		this.width = width;
		this.height = height;
		this.rate = rate;
		this.threads = threads;
		mw = width + 15 >> 4;
		mh = height + 15 >> 4;
		lw = mw * 16;
		cw = mw * 8;
		now = planes();
		seen = planes();
		made = planes();
		mx = new int[mw * mh];
		my = new int[mw * mh];
		wasX = new int[mw * mh];
		wasY = new int[mw * mh];
		moved = new boolean[mw * mh];
		count[0] = new byte[mw * mh * 16];
		count[1] = new byte[mw * mh * 4];
		count[2] = new byte[mw * mh * 4];
		bands = new Band[Math.max(1, Math.min(parts, mh / 4))];
		for (int i = 0; i < bands.length; i++) bands[i] = new Band(mh * i / bands.length, mh * (i + 1) / bands.length);
		// bits a point may take in the long run
		bitsWanted = (0.25 + 0.75 * quality) * width * height * Math.pow(30.0 / rate, 0.4);
		qp = 24;
		every = rate * 2;
	}

	private byte[][] planes() {
		return new byte[][]{new byte[lw * mh * 16], new byte[cw * mh * 8], new byte[cw * mh * 8]};
	}

	// ---------------------------------------------------------------- heads

	/** Size and kind of the film (without its first zeros). */
	public byte[] sequence() {
		Bits b = new Bits();
		int level = width * height > 2200 * 1100 || rate > 30 && width * height > 1300 * 750 ? 51 : 42;
		b.put(66, 8);
		b.put(0xC0, 8);
		b.put(level, 8);
		b.ue(0);
		b.ue(4); // numbers of pictures have eight bits
		b.ue(2); // shown in the order they are written
		b.ue(1);
		b.put(0, 1);
		b.ue(mw - 1);
		b.ue(mh - 1);
		b.put(1, 1);
		b.put(1, 1);
		int right = lw - width >> 1, below = mh * 16 - height >> 1;
		b.put(right + below > 0 ? 1 : 0, 1);
		if (right + below > 0) {
			b.ue(0);
			b.ue(right);
			b.ue(0);
			b.ue(below);
		}
		b.put(1, 1);
		b.put(0, 2);
		b.put(1, 1); // colours as television has them
		b.put(5, 3);
		b.put(0, 1);
		b.put(1, 1);
		b.put(1, 8);
		b.put(1, 8);
		b.put(1, 8);
		b.put(0, 1);
		b.put(1, 1);
		b.put(1, 32);
		b.put(rate * 2, 32);
		b.put(1, 1);
		b.put(0, 2);
		b.put(0, 1);
		b.put(1, 1); // nothing has to wait for another picture
		b.put(1, 1);
		b.ue(0);
		b.ue(0);
		b.ue(10);
		b.ue(10);
		b.ue(0);
		b.ue(1);
		b.end();
		return b.unit(0x67);
	}

	public byte[] picture() {
		Bits b = new Bits();
		b.ue(0);
		b.ue(0);
		b.put(0, 2);
		b.ue(0);
		b.ue(0);
		b.ue(0);
		b.put(0, 3);
		b.se(0);
		b.se(0);
		b.se(0);
		b.put(1, 1);
		b.put(0, 2);
		b.end();
		return b.unit(0x68);
	}

	// ---------------------------------------------------------------- a picture

	/** What a picture became: its units, and whether a player can begin with it. */
	public record Written(List<byte[]> units, boolean first) {
	}

	/**
	 * @param rgb    four bytes for each point: red, green, blue and one that does not matter
	 * @param bottom the first row is the lowest one
	 */
	public Written add(byte[] rgb, boolean bottom) {
		each(b -> b.colours(rgb, bottom));
		boolean first = number % every == 0;
		if (first) number = 0;
		int q = qp;
		each(b -> b.write(first, q));
		List<byte[]> units = new ArrayList<>();
		long bits = 0;
		for (Band b : bands) {
			units.add(b.unit);
			bits += b.unit.length * 8L;
		}
		// slowly towards the bits it may have; a first picture always takes more
		owed = Math.max(-4, Math.min(4, owed + (bits / bitsWanted - 1) * (first ? 0.25 : 1)));
		if (owed > 1.5 && qp < 34) {
			qp++;
			owed *= 0.5;
		} else if (owed < -1.5 && qp > 17) {
			qp--;
			owed *= 0.5;
		}
		byte[][] t = seen;
		seen = made;
		made = t;
		System.arraycopy(mx, 0, wasX, 0, mx.length);
		System.arraycopy(my, 0, wasY, 0, my.length);
		number++;
		if (first) id = id + 1 & 1;
		return new Written(units, first);
	}

	/** How coarse it is now: 17 (fine) to 34. */
	public int coarse() {
		return qp;
	}

	/** Light of the last picture as a player sees it (tests). */
	byte[][] shown() {
		return seen;
	}

	int stride() {
		return lw;
	}

	private interface Work {
		void on(Band b);
	}

	private void each(Work w) {
		List<Callable<Void>> all = new ArrayList<>();
		for (Band b : bands) all.add(() -> {
			w.on(b);
			return null;
		});
		try {
			if (threads == null) for (Callable<Void> c : all) c.call();
			else for (Future<Void> f : threads.invokeAll(all)) f.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		} catch (ExecutionException e) {
			throw new IllegalStateException(e.getCause());
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/** Some rows of blocks, written by one thread. */
	private final class Band {
		final int from, to;
		final Bits out = new Bits();
		byte[] unit;
		private int skipped, q, cq;
		private boolean first;

		private final int[] guess = new int[256], guessU = new int[64], guessV = new int[64], best = new int[256];
		private final int[] block = new int[16], coef = new int[16 * 16], dc = new int[16], pair = new int[8], line = new int[16], flat = new int[4];
		private final int[] colour = new int[2 * 4 * 16];
		/** The surroundings of a block in the picture before: 21 by 21, and halves between them. */
		private final int[] area = new int[22 * 22], half = new int[22 * 22];

		Band(int from, int to) {
			this.from = from;
			this.to = to;
		}

		void colours(byte[] rgb, boolean bottom) {
			byte[] y = now[0], u = now[1], v = now[2];
			for (int row = from * 16; row < to * 16; row += 2) {
				int r0 = Math.min(row, height - 1), r1 = Math.min(row + 1, height - 1);
				int a = (bottom ? height - 1 - r0 : r0) * width * 4, b = (bottom ? height - 1 - r1 : r1) * width * 4;
				for (int x = 0; x < lw; x += 2) {
					int x0 = Math.min(x, width - 1) * 4, x1 = Math.min(x + 1, width - 1) * 4, sr = 0, sg = 0, sb = 0;
					for (int k = 0; k < 4; k++) {
						int p = ((k & 2) == 0 ? a : b) + ((k & 1) == 0 ? x0 : x1), r = rgb[p] & 255, g = rgb[p + 1] & 255, l = rgb[p + 2] & 255;
						sr += r;
						sg += g;
						sb += l;
						y[(row + (k >> 1)) * lw + x + (k & 1)] = (byte) (16 + (11966 * r + 40254 * g + 4064 * l + 32768 >> 16));
					}
					int c = (row >> 1) * cw + (x >> 1);
					u[c] = (byte) (128 + (-6596 * sr - 22189 * sg + 28784 * sb + 131072 >> 18));
					v[c] = (byte) (128 + (28784 * sr - 26145 * sg - 2639 * sb + 131072 >> 18));
				}
			}
		}

		void write(boolean first, int q) {
			this.first = first;
			this.q = q;
			cq = q < 30 ? q : COLOUR_QP[q - 30];
			skipped = 0;
			out.clear();
			out.ue(from * mw);
			out.ue(first ? 7 : 5);
			out.ue(0);
			out.put(first ? 0 : number & 255, 8);
			if (first) {
				out.ue(id);
				out.put(0, 2);
			} else {
				out.put(0, 1);
				out.put(0, 1);
				out.put(0, 1);
			}
			out.se(q - 26);
			out.ue(1);
			for (int y = from; y < to; y++) for (int x = 0; x < mw; x++) one(x, y);
			if (!first && skipped > 0) out.ue(skipped);
			out.end();
			unit = out.unit(first ? 0x65 : 0x61);
		}

		// ------------------------------------------------------------ choosing

		private int nx, ny;

		/** Where the neighbours say this block came from. */
		private void near(int x, int y) {
			int m = y * mw + x, a = x > 0 ? m - 1 : -1, b = y > from ? m - mw : -1, c = y > from && x + 1 < mw ? m - mw + 1 : y > from && x > 0 ? m - mw - 1 : -1;
			if (b < 0 && c < 0 && a >= 0) {
				nx = moved[a] ? mx[a] : 0;
				ny = moved[a] ? my[a] : 0;
				return;
			}
			boolean ma = a >= 0 && moved[a], mb = b >= 0 && moved[b], mc = c >= 0 && moved[c];
			if ((ma ? 1 : 0) + (mb ? 1 : 0) + (mc ? 1 : 0) == 1) {
				int k = ma ? a : mb ? b : c;
				nx = mx[k];
				ny = my[k];
				return;
			}
			nx = middle(ma ? mx[a] : 0, mb ? mx[b] : 0, mc ? mx[c] : 0);
			ny = middle(ma ? my[a] : 0, mb ? my[b] : 0, mc ? my[c] : 0);
		}

		private static int middle(int a, int b, int c) {
			return Math.max(Math.min(a, b), Math.min(Math.max(a, b), c));
		}

		private void one(int x, int y) {
			int m = y * mw + x;
			if (first) {
				inside(x, y, false);
				return;
			}
			near(x, y);
			int px = nx, py = ny, sx = px, sy = py;
			// what a skipped block would do
			if (x == 0 || y == from || moved[m - 1] && mx[m - 1] == 0 && my[m - 1] == 0 || moved[m - mw] && mx[m - mw] == 0 && my[m - mw] == 0) sx = sy = 0;
			int cost = search(x, y, px, py, sx, sy);
			if (cost > 2200 && sideways(x, y, cost)) {
				inside(x, y, true);
				return;
			}
			predict(x, y, bx, by, guess);
			colourAt(x, y, bx, by);
			int cbp = 0;
			for (int k = 0; k < 16; k++) {
				take(x, y, k);
				int any = lump(k * 16, q, false);
				if (any != 0) cbp |= 1 << (k >> 2);
				count[0][small(x, y, BX[k], BY[k])] = (byte) any;
			}
			int c = colours(x, y, false);
			cbp |= c << 4;
			moved[m] = true;
			mx[m] = bx;
			my[m] = by;
			for (int k = 0; k < 16; k++) {
				if ((cbp >> (k >> 2) & 1) == 0) count[0][small(x, y, BX[k], BY[k])] = 0;
				place(x, y, k, (cbp >> (k >> 2) & 1) != 0 && count[0][small(x, y, BX[k], BY[k])] != 0);
			}
			if (cbp == 0 && bx == sx && by == sy) {
				skipped++;
				return;
			}
			out.ue(skipped);
			skipped = 0;
			out.ue(0);
			out.se(bx - px);
			out.se(by - py);
			out.ue(CBP_CODE[cbp]);
			if (cbp == 0) return;
			out.se(0);
			for (int k = 0; k < 16; k++) {
				if ((cbp >> (k >> 2) & 1) == 0) continue;
				Coefficients.write(out, coef, k * 16, 16, around(0, x, y, BX[k], BY[k], 4));
			}
			colourBits(x, y, c);
		}

		private int bx, by;

		private int search(int x, int y, int px, int py, int sx, int sy) {
			int m = y * mw + x;
			bx = sx;
			by = sy;
			int least = cost(x, y, sx >> 2, sy >> 2, Integer.MAX_VALUE), gx = sx >> 2, gy = sy >> 2;
			int[] tx = {0, px, x > 0 ? mx[m - 1] : 0, y > from ? mx[m - mw] : 0, wasX[m], x + 1 < mw ? wasX[m + 1] : 0, y + 1 < mh ? wasX[m + mw] : 0};
			int[] ty = {0, py, x > 0 ? my[m - 1] : 0, y > from ? my[m - mw] : 0, wasY[m], x + 1 < mw ? wasY[m + 1] : 0, y + 1 < mh ? wasY[m + mw] : 0};
			for (int i = 0; i < tx.length; i++) {
				int cx = bound(tx[i] + 2 >> 2, x, mw), cy = bound(ty[i] + 2 >> 2, y, mh), c = cost(x, y, cx, cy, least);
				if (c < least) {
					least = c;
					gx = cx;
					gy = cy;
				}
			}
			for (int step = least > 1500 ? 8 : 2; step > 0; ) {
				int ox = gx, oy = gy;
				for (int d = 0; d < 8; d++) {
					int cx = bound(ox + DX[d] * step, x, mw), cy = bound(oy + DY[d] * step, y, mh), c = cost(x, y, cx, cy, least);
					if (c < least) {
						least = c;
						gx = cx;
						gy = cy;
					}
				}
				if (gx == ox && gy == oy) step >>= 1;
			}
			// between the points; moving where the neighbours moved costs fewer bits
			int fx = gx * 4, fy = gy * 4, fine = fineCost(x, y, fx, fy, px, py, sx, sy);
			int s = fineCost(x, y, sx, sy, px, py, sx, sy);
			if (s <= fine) {
				fine = s;
				fx = sx;
				fy = sy;
			}
			for (int step = 2; step > 0; step--) {
				int ox = fx, oy = fy;
				for (int d = 0; d < 8; d++) {
					int cx = ox + DX[d] * step, cy = oy + DY[d] * step, c = fineCost(x, y, cx, cy, px, py, sx, sy);
					if (c < fine) {
						fine = c;
						fx = cx;
						fy = cy;
					}
				}
			}
			bx = fx;
			by = fy;
			return fine;
		}

		/** A block never comes from farther outside than its own size. */
		private int bound(int v, int at, int all) {
			return Math.max(Math.max(-at * 16 - 12, -400), Math.min(Math.min((all - 1 - at) * 16 + 12, 400), v));
		}

		private int fineCost(int x, int y, int vx, int vy, int px, int py, int sx, int sy) {
			predict(x, y, vx, vy, best);
			byte[] a = now[0];
			int sum = 0;
			for (int j = 0, k = 0; j < 16; j++) {
				int p = (y * 16 + j) * lw + x * 16;
				for (int i = 0; i < 16; i++, k++) sum += Math.abs((a[p + i] & 255) - best[k]);
			}
			int far = 32 - Integer.numberOfLeadingZeros(Math.abs(vx - px)) + 32 - Integer.numberOfLeadingZeros(Math.abs(vy - py));
			return sum + (vx == sx && vy == sy ? -(q << 1) : far * (q >> 2));
		}

		/** Difference to a place at whole points; stops when it gets worse than {@code most}. */
		private int cost(int x, int y, int vx, int vy, int most) {
			byte[] a = now[0], b = seen[0];
			int ax = x * 16, ay = y * 16, ox = ax + vx, oy = ay + vy, sum = 0;
			boolean whole = ox >= 0 && oy >= 0 && ox + 16 <= lw && oy + 16 <= mh * 16;
			for (int j = 0; j < 16; j++) {
				int p = (ay + j) * lw + ax;
				if (whole) {
					int r = (oy + j) * lw + ox;
					for (int i = 0; i < 16; i++) sum += Math.abs((a[p + i] & 255) - (b[r + i] & 255));
				} else {
					int r = Math.max(0, Math.min(mh * 16 - 1, oy + j)) * lw;
					for (int i = 0; i < 16; i++) sum += Math.abs((a[p + i] & 255) - (b[r + Math.max(0, Math.min(lw - 1, ox + i))] & 255));
				}
				if (sum >= most) return Integer.MAX_VALUE;
			}
			return sum;
		}

		/** Whether its neighbours in the picture itself say more about a block than the picture before. */
		private boolean sideways(int x, int y, int cost) {
			return fromInside(x, y) + 400 < cost;
		}

		// ------------------------------------------------------------ from the picture before

		private static int clip(int v) {
			return v < 0 ? 0 : v > 255 ? 255 : v;
		}

		private static int six(int a, int b, int c, int d, int e, int f) {
			return a - 5 * b + 20 * c + 20 * d - 5 * e + f;
		}

		/** Light of a block moved by quarters of a point. */
		private void predict(int x, int y, int vx, int vy, int[] to) {
			byte[] s = seen[0];
			int fx = vx & 3, fy = vy & 3, ox = x * 16 + (vx >> 2), oy = y * 16 + (vy >> 2), h = mh * 16;
			boolean whole = ox >= 2 && oy >= 2 && ox + 20 <= lw && oy + 20 <= h;
			if (fx == 0 && fy == 0 && whole) {
				for (int j = 0, k = 0; j < 16; j++) {
					int r = (oy + j) * lw + ox;
					for (int i = 0; i < 16; i++) to[k++] = s[r + i] & 255;
				}
				return;
			}
			int[] a = area;
			for (int j = 0; j < 22; j++) {
				int r = (whole ? Math.min(oy + j - 2, h - 1) : Math.max(0, Math.min(h - 1, oy + j - 2))) * lw;
				if (whole) for (int i = 0; i < 22; i++) a[j * 22 + i] = s[r + Math.min(ox + i - 2, lw - 1)] & 255;
				else for (int i = 0; i < 22; i++) a[j * 22 + i] = s[r + Math.max(0, Math.min(lw - 1, ox + i - 2))] & 255;
			}
			if (fx == 0 && fy == 0) {
				for (int j = 0, k = 0; j < 16; j++) for (int i = 0; i < 16; i++) to[k++] = a[(j + 2) * 22 + i + 2];
			} else if (fy == 0) {
				for (int j = 0, k = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
					int p = (j + 2) * 22 + i + 2, b = across(p);
					to[k++] = fx == 2 ? b : b + a[fx == 1 ? p : p + 1] + 1 >> 1;
				}
			} else if (fx == 0) {
				for (int j = 0, k = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
					int p = (j + 2) * 22 + i + 2, b = down(p);
					to[k++] = fy == 2 ? b : b + a[fy == 1 ? p : p + 22] + 1 >> 1;
				}
			} else if (fx == 2 || fy == 2) {
				// the very middle between four points, from halves that are not rounded yet
				for (int j = 0; j < 21; j++) for (int i = 0; i < 16; i++) {
					int p = j * 22 + i + 2;
					half[p] = six(a[p - 2], a[p - 1], a[p], a[p + 1], a[p + 2], a[p + 3]);
				}
				for (int j = 0, k = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
					int p = (j + 2) * 22 + i + 2, c = clip(six(half[p - 44], half[p - 22], half[p], half[p + 22], half[p + 44], half[p + 66]) + 512 >> 10);
					if (fx != 2) c = c + down(fx == 1 ? p : p + 1) + 1 >> 1;
					else if (fy != 2) c = c + across(fy == 1 ? p : p + 22) + 1 >> 1;
					to[k++] = c;
				}
			} else {
				for (int j = 0, k = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
					int p = (j + 2) * 22 + i + 2;
					to[k++] = across(fy == 1 ? p : p + 22) + down(fx == 1 ? p : p + 1) + 1 >> 1;
				}
			}
		}

		private int across(int p) {
			int[] a = area;
			return clip(six(a[p - 2], a[p - 1], a[p], a[p + 1], a[p + 2], a[p + 3]) + 16 >> 5);
		}

		private int down(int p) {
			int[] a = area;
			return clip(six(a[p - 44], a[p - 22], a[p], a[p + 22], a[p + 44], a[p + 66]) + 16 >> 5);
		}

		private void colourAt(int x, int y, int vx, int vy) {
			int fx = vx & 7, fy = vy & 7, ox = x * 8 + (vx >> 3), oy = y * 8 + (vy >> 3), h = mh * 8;
			for (int c = 1; c < 3; c++) {
				byte[] s = seen[c];
				int[] to = c == 1 ? guessU : guessV;
				for (int j = 0, k = 0; j < 8; j++) {
					int r0 = Math.max(0, Math.min(h - 1, oy + j)) * cw, r1 = Math.max(0, Math.min(h - 1, oy + j + 1)) * cw;
					for (int i = 0; i < 8; i++) {
						int c0 = Math.max(0, Math.min(cw - 1, ox + i)), c1 = Math.max(0, Math.min(cw - 1, ox + i + 1));
						to[k++] = (8 - fx) * (8 - fy) * (s[r0 + c0] & 255) + fx * (8 - fy) * (s[r0 + c1] & 255) + (8 - fx) * fy * (s[r1 + c0] & 255) + fx * fy * (s[r1 + c1] & 255) + 32 >> 6;
					}
				}
			}
		}

		// ------------------------------------------------------------ from its neighbours

		private int way;

		/** Fills {@link #guess} with the best of three simple guesses; the difference that is left. */
		private int fromInside(int x, int y) {
			byte[] p = made[0], a = now[0];
			int at = y * 16 * lw + x * 16, least = Integer.MAX_VALUE;
			boolean up = y > from, left = x > 0;
			for (int w = 0; w < 3; w++) {
				if (w == 0 && !up || w == 1 && !left) continue;
				int flat = 128;
				if (w == 2 && (up || left)) {
					flat = 0;
					for (int i = 0; i < 16; i++) flat += (up ? p[at - lw + i] & 255 : 0) + (left ? p[at + i * lw - 1] & 255 : 0);
					flat = up && left ? flat + 16 >> 5 : flat + 8 >> 4;
				}
				int sum = 0;
				for (int j = 0; j < 16; j++) for (int i = 0; i < 16; i++) {
					int g = w == 0 ? p[at - lw + i] & 255 : w == 1 ? p[at + j * lw - 1] & 255 : flat;
					best[j * 16 + i] = g;
					sum += Math.abs((a[at + j * lw + i] & 255) - g);
				}
				if (sum < least) {
					least = sum;
					way = w;
					System.arraycopy(best, 0, guess, 0, 256);
				}
			}
			return least;
		}

		private void inside(int x, int y, boolean between) {
			int m = y * mw + x;
			fromInside(x, y);
			// colours: from above, from the left, or flat
			boolean up = y > from, left = x > 0;
			int at = y * 8 * cw + x * 8, mode = way == 0 ? 2 : way == 1 ? 1 : 0;
			for (int c = 1; c < 3; c++) {
				byte[] p = made[c];
				int[] to = c == 1 ? guessU : guessV;
				for (int j = 0; j < 8; j++) for (int i = 0; i < 8; i++) to[j * 8 + i] = mode == 2 ? p[at - cw + i] & 255 : mode == 1 ? p[at + j * cw - 1] & 255 : 0;
				if (mode != 0) continue;
				for (int b = 0; b < 4; b++) {
					int ox = (b & 1) * 4, oy = (b >> 1) * 4, u = 0, l = 0;
					for (int i = 0; i < 4; i++) {
						if (up) u += p[at - cw + ox + i] & 255;
						if (left) l += p[at + (oy + i) * cw - 1] & 255;
					}
					int v;
					if (b == 1 && up) v = u + 2 >> 2;
					else if (b == 2 && left) v = l + 2 >> 2;
					else v = up && left ? u + l + 4 >> 3 : up ? u + 2 >> 2 : left ? l + 2 >> 2 : 128;
					for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) to[(oy + j) * 8 + ox + i] = v;
				}
			}
			boolean any = false;
			for (int k = 0; k < 16; k++) {
				take(x, y, k);
				transform();
				dc[BY[k] * 4 + BX[k]] = block[0];
				int n = quantise(coef, k * 16, q, true, true);
				any |= n != 0;
				count[0][small(x, y, BX[k], BY[k])] = (byte) n;
			}
			averages(true);
			int qb = 16 + q / 6, f = (1 << qb) / 3, mf = QUANT[q % 6 * 3];
			for (int i = 0; i < 16; i++) {
				int v = dc[i];
				int l = (int) ((long) Math.abs(v) * mf + f >> qb);
				dc[i] = v < 0 ? -l : l;
			}
			for (int i = 0; i < 16; i++) line[i] = dc[ZIGZAG[i]];
			averages(false);
			int s = SCALE[q % 6 * 3] << 4;
			for (int i = 0; i < 16; i++) dc[i] = q >= 36 ? dc[i] * s << q / 6 - 6 : dc[i] * s + (1 << 5 - q / 6) >> 6 - q / 6;
			int c = colours(x, y, true);
			for (int k = 0; k < 16; k++) {
				if (!any) count[0][small(x, y, BX[k], BY[k])] = 0;
				spread(k * 16, q, 1, any);
				block[0] = dc[BY[k] * 4 + BX[k]];
				back(made[0], (y * 16 + BY[k] * 4) * lw + x * 16 + BX[k] * 4, lw, guess, (BY[k] * 16 + BX[k]) * 4, 16);
			}
			moved[m] = false;
			mx[m] = my[m] = 0;
			if (between) {
				out.ue(skipped);
				skipped = 0;
			}
			out.ue((between ? 5 : 0) + 1 + way + 4 * c + (any ? 12 : 0));
			out.ue(mode);
			out.se(0);
			Coefficients.write(out, line, 0, 16, around(0, x, y, 0, 0, 4));
			if (any) for (int k = 0; k < 16; k++) Coefficients.write(out, coef, k * 16 + 1, 15, around(0, x, y, BX[k], BY[k], 4));
			colourBits(x, y, c);
		}

		/** Sums and differences of the sixteen averages; {@code there}: on the way into the film, halved. */
		private void averages(boolean there) {
			int[] d = dc;
			for (int i = 0; i < 4; i++) {
				int a = d[i * 4] + d[i * 4 + 1], b = d[i * 4] - d[i * 4 + 1], c = d[i * 4 + 2] + d[i * 4 + 3], e = d[i * 4 + 2] - d[i * 4 + 3];
				d[i * 4] = a + c;
				d[i * 4 + 1] = a - c;
				d[i * 4 + 2] = b - e;
				d[i * 4 + 3] = b + e;
			}
			for (int i = 0; i < 4; i++) {
				int a = d[i] + d[i + 4], b = d[i] - d[i + 4], c = d[i + 8] + d[i + 12], e = d[i + 8] - d[i + 12];
				d[i] = a + c;
				d[i + 4] = a - c;
				d[i + 8] = b - e;
				d[i + 12] = b + e;
				if (there) for (int j = 0; j < 16; j += 4) d[i + j] = d[i + j] + 1 >> 1;
			}
		}

		// ------------------------------------------------------------ what is left

		private int small(int x, int y, int i, int j) {
			return (y * 4 + j) * mw * 4 + x * 4 + i;
		}

		/** How many numbers the small blocks to the left and above have. */
		private int around(int c, int x, int y, int i, int j, int side) {
			int cx = x * side + i, cy = y * side + j, row = mw * side;
			boolean left = cx > 0, up = cy > from * side;
			byte[] n = count[c];
			int a = left ? n[cy * row + cx - 1] : 0, b = up ? n[(cy - 1) * row + cx] : 0;
			return left && up ? a + b + 1 >> 1 : a + b;
		}

		/** The difference between a small block of light and its guess. */
		private void take(int x, int y, int k) {
			byte[] a = now[0];
			int p = (y * 16 + BY[k] * 4) * lw + x * 16 + BX[k] * 4, g = (BY[k] * 16 + BX[k]) * 4;
			for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) block[j * 4 + i] = (a[p + j * lw + i] & 255) - guess[g + j * 16 + i];
		}

		private int lump(int at, int q, boolean in) {
			transform();
			return quantise(coef, at, q, in, false);
		}

		private void transform() {
			int[] b = block;
			for (int i = 0; i < 16; i += 4) {
				int p = b[i] + b[i + 3], r = b[i + 1] + b[i + 2], s = b[i + 1] - b[i + 2], t = b[i] - b[i + 3];
				b[i] = p + r;
				b[i + 1] = 2 * t + s;
				b[i + 2] = p - r;
				b[i + 3] = t - 2 * s;
			}
			for (int i = 0; i < 4; i++) {
				int p = b[i] + b[i + 12], r = b[i + 4] + b[i + 8], s = b[i + 4] - b[i + 8], t = b[i] - b[i + 12];
				b[i] = p + r;
				b[i + 4] = 2 * t + s;
				b[i + 8] = p - r;
				b[i + 12] = t - 2 * s;
			}
		}

		/** Into {@code coef} in the order of the zigzag; how many are left. */
		private int quantise(int[] coef, int at, int q, boolean in, boolean apart) {
			int qb = 15 + q / 6, f = (1 << qb) / (in ? 3 : 6), m = q % 6 * 3, n = 0;
			if (apart) coef[at] = 0;
			for (int i = apart ? 1 : 0; i < 16; i++) {
				int z = ZIGZAG[i], v = block[z], l = Math.abs(v) * QUANT[m + KIND[z]] + f >> qb;
				coef[at + i] = v < 0 ? -l : l;
				if (l != 0) n++;
			}
			return n;
		}

		private void spread(int at, int q, int begin, boolean any) {
			Arrays.fill(block, 0);
			if (!any) return;
			int m = q % 6 * 3, s = q / 6;
			for (int i = begin; i < 16; i++) {
				int z = ZIGZAG[i];
				block[z] = coef[at + i] * SCALE[m + KIND[z]] << s;
			}
		}

		private void place(int x, int y, int k, boolean any) {
			int g = (BY[k] * 16 + BX[k]) * 4, p = (y * 16 + BY[k] * 4) * lw + x * 16 + BX[k] * 4;
			if (!any) {
				for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) made[0][p + j * lw + i] = (byte) guess[g + j * 16 + i];
				return;
			}
			spread(k * 16, q, 0, true);
			back(made[0], p, lw, guess, g, 16);
		}

		/** The way back, as a player does it. */
		private void back(byte[] to, int p, int stride, int[] g, int from, int row) {
			int[] b = block;
			for (int i = 0; i < 16; i += 4) {
				int e = b[i] + b[i + 2], f = b[i] - b[i + 2], h = (b[i + 1] >> 1) - b[i + 3], l = b[i + 1] + (b[i + 3] >> 1);
				b[i] = e + l;
				b[i + 1] = f + h;
				b[i + 2] = f - h;
				b[i + 3] = e - l;
			}
			for (int i = 0; i < 4; i++) {
				int e = b[i] + b[i + 8], f = b[i] - b[i + 8], h = (b[i + 4] >> 1) - b[i + 12], l = b[i + 4] + (b[i + 12] >> 1);
				to[p + i] = (byte) clip(g[from + i] + (e + l + 32 >> 6));
				to[p + stride + i] = (byte) clip(g[from + row + i] + (f + h + 32 >> 6));
				to[p + 2 * stride + i] = (byte) clip(g[from + 2 * row + i] + (f - h + 32 >> 6));
				to[p + 3 * stride + i] = (byte) clip(g[from + 3 * row + i] + (e - l + 32 >> 6));
			}
		}

		/** Both colours: 0 nothing is left, 1 only averages, 2 everything. The finished block goes into the picture. */
		private int colours(int x, int y, boolean in) {
			boolean some = false, all = false;
			int qb = 16 + cq / 6, f = (1 << qb) / (in ? 3 : 6), mf = QUANT[cq % 6 * 3];
			for (int c = 0; c < 2; c++) {
				byte[] a = now[c + 1];
				int[] g = c == 0 ? guessU : guessV, d = flat;
				for (int k = 0; k < 4; k++) {
					int ox = (k & 1) * 4, oy = (k >> 1) * 4, p = (y * 8 + oy) * cw + x * 8 + ox;
					for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) block[j * 4 + i] = (a[p + j * cw + i] & 255) - g[(oy + j) * 8 + ox + i];
					transform();
					d[k] = block[0];
					int n = quantise(colour, (c * 4 + k) * 16, cq, in, true);
					all |= n != 0;
					count[c + 1][((y * 2 + (k >> 1)) * mw + x) * 2 + (k & 1)] = (byte) n;
				}
				int s0 = d[0] + d[1], s1 = d[0] - d[1], s2 = d[2] + d[3], s3 = d[2] - d[3];
				int[] w = {s0 + s2, s1 + s3, s0 - s2, s1 - s3};
				for (int k = 0; k < 4; k++) {
					int l = (int) ((long) Math.abs(w[k]) * mf + f >> qb);
					pair[c * 4 + k] = w[k] < 0 ? -l : l;
					some |= l != 0;
				}
			}
			int kind = all ? 2 : some ? 1 : 0;
			for (int c = 0; c < 2; c++) {
				int[] g = c == 0 ? guessU : guessV;
				int p0 = pair[c * 4], p1 = pair[c * 4 + 1], p2 = pair[c * 4 + 2], p3 = pair[c * 4 + 3];
				int[] w = {p0 + p1 + p2 + p3, p0 - p1 + p2 - p3, p0 + p1 - p2 - p3, p0 - p1 - p2 + p3};
				for (int k = 0; k < 4; k++) {
					Arrays.fill(block, 0);
					if (kind == 2) {
						int m = cq % 6 * 3, s = cq / 6;
						for (int i = 1; i < 16; i++) block[ZIGZAG[i]] = colour[(c * 4 + k) * 16 + i] * SCALE[m + KIND[ZIGZAG[i]]] << s;
					} else count[c + 1][((y * 2 + (k >> 1)) * mw + x) * 2 + (k & 1)] = 0;
					block[0] = (w[k] * (SCALE[cq % 6 * 3] << 4) << cq / 6) >> 5;
					int ox = (k & 1) * 4, oy = (k >> 1) * 4;
					back(made[c + 1], (y * 8 + oy) * cw + x * 8 + ox, cw, g, oy * 8 + ox, 8);
				}
			}
			return kind;
		}

		private void colourBits(int x, int y, int kind) {
			if (kind == 0) return;
			Coefficients.write(out, pair, 0, 4, -1);
			Coefficients.write(out, pair, 4, 4, -1);
			if (kind < 2) return;
			for (int c = 0; c < 2; c++) for (int k = 0; k < 4; k++) Coefficients.write(out, colour, (c * 4 + k) * 16 + 1, 15, around(c + 1, x, y, k & 1, k >> 1, 2));
		}
	}

	private static final int[] DX = {-1, 1, 0, 0, -1, 1, -1, 1}, DY = {0, 0, -1, 1, -1, -1, 1, 1};
}
