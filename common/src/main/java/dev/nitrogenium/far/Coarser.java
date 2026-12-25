package dev.nitrogenium.far;

import static dev.nitrogenium.far.Field.N;

/**
 * Makes the next level of detail: four columns become one. Something is where at least two of the four have something, so
 * hills keep their height and walls stay up; colours are averaged as light. What is thinner than half a new column is
 * joined with what is next to it: far away nobody could see it, and it would cost as much as the rest.
 */
final class Coarser {
	/** Colours of what a palette number stands for. */
	interface Colours {
		/** 0xRRGGBB; {@code side}: as seen from the side. */
		int colour(int matter, boolean side);

		/** Of 256: how much of the ground a plant hides from above. */
		int hides(int matter);
	}

	private final Field.Columns out = new Field.Columns(N / 2);
	private final int[] at = new int[4], end = new int[4], edges = new int[512];
	/** The plant that stands on the next run of each column. */
	private final long[] plant = new long[4];

	/**
	 * A quarter of the level above.
	 *
	 * @param level of the field given
	 */
	Field.Columns quarter(Field f, int level, Colours colours) {
		out.clear();
		int thin = 1 << level;
		for (int z = 0; z < N; z += 2) {
			for (int x = 0; x < N; x += 2) {
				int i = z * N + x;
				at[0] = f.start[i];
				at[1] = end[0] = f.start[i + 1];
				end[1] = f.start[i + 2];
				at[2] = f.start[i + N];
				at[3] = end[2] = f.start[i + N + 1];
				end[3] = f.start[i + N + 2];
				if (end[1] > at[0] || end[3] > at[2]) column(f.runs, level == 0 ? colours : null, thin);
				out.next();
			}
		}
		return out;
	}

	private void column(long[] runs, Colours colours, int thin) {
		// every height where one of them changes, from the top down
		int edge = 0;
		for (int c = 0; c < 4; c++) {
			for (int k = at[c]; k < end[c] && edge < edges.length - 1; k++) {
				edges[edge++] = -Field.top(runs[k]);
				edges[edge++] = -Field.bottom(runs[k]);
			}
		}
		java.util.Arrays.sort(edges, 0, edge);
		java.util.Arrays.fill(plant, 0L);
		for (int e = 0; e + 1 < edge; e++) {
			int top = -edges[e], bottom = -edges[e + 1];
			if (top == bottom) continue;
			int solid = 0, water = 0, glow = 0, lamp = 0, sky = 0;
			float r = 0f, g = 0f, b = 0f, wr = 0f, wg = 0f, wb = 0f;
			for (int c = 0; c < 4; c++) {
				while (at[c] < end[c] && Field.bottom(runs[at[c]]) >= top) at[c]++;
				if (at[c] == end[c]) continue;
				long run = runs[at[c]];
				if (Field.top(run) < top) continue;
				int m = Field.matter(run), kind = Field.kind(run);
				if (kind == Field.THIN) {
					plant[c] = run;
					continue;
				}
				if (colours != null) {
					m = colours.colour(m, covered(run));
					long p = plant[c];
					if (p != 0L && Field.bottom(p) == Field.top(run)) m = mix(m, colours.colour(Field.matter(p), true), colours.hides(Field.matter(p)));
				}
				float cr = light(m >> 16 & 255), cg = light(m >> 8 & 255), cb = light(m & 255);
				lamp = Math.max(lamp, Field.lamp(run));
				sky = Math.max(sky, Field.sky(run));
				if (kind == Field.WATER) {
					water++;
					wr += cr;
					wg += cg;
					wb += cb;
				} else {
					solid++;
					if (kind == Field.GLOW) glow++;
					r += cr;
					g += cg;
					b += cb;
				}
			}
			if (solid + water < 2) continue;
			boolean wet = solid < 2 && water > 0 && water >= solid;
			int n = wet ? water : solid;
			int colour = wet ? number(wr / n) << 16 | number(wg / n) << 8 | number(wb / n) : number(r / n) << 16 | number(g / n) << 8 | number(b / n);
			put(Field.run(colour, (lamp + 2) / 3 * 3, sky > 13 ? 15 : sky & 14, wet ? Field.WATER : glow * 2 > solid ? Field.GLOW : Field.SOLID, bottom, top), thin);
		}
	}

	private static int mix(int a, int b, int part) {
		int out = 0;
		for (int s = 16; s >= 0; s -= 8) out = out << 8 | (a >> s & 255) + ((b >> s & 255) - (a >> s & 255)) * part / 256;
		return out;
	}

	/** Something lies on it, only its sides can be seen. */
	private boolean covered(long run) {
		long last = out.last();
		return last != 0L && Field.bottom(last) == Field.top(run);
	}

	private void put(long run, int thin) {
		long last = out.last();
		if (last != 0L) {
			int gap = Field.bottom(last) - Field.top(run);
			boolean wet = Field.kind(last) == Field.WATER, same = wet == (Field.kind(run) == Field.WATER);
			if (same && gap < thin) {
				int d = apart(Field.matter(last), Field.matter(run));
				if (d < 40 || Field.top(last) - Field.bottom(last) < thin || Field.top(run) - Field.bottom(run) < thin) {
					out.change(longer(last, Field.bottom(run)));
					return;
				}
				if (gap > 0) out.change(longer(last, Field.top(run)));
			}
		}
		out.add(run);
	}

	/** Down to that height. */
	static long longer(long run, int bottom) {
		return run & ~(4095L << 32) | (long) (bottom + Field.UP) << 32;
	}

	private static int apart(int a, int b) {
		return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
	}

	private static float light(int c) {
		return c * c;
	}

	private static int number(float light) {
		return Math.min(255, (int) (Math.sqrt(light) + 0.5));
	}
}
