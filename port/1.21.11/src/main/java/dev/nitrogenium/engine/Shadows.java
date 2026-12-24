package dev.nitrogenium.engine;

import java.util.Arrays;

/** The terrain as the light sees it: every section in the box of a shadow map, whatever the camera looks at. */
final class Shadows {
	private final Grid grid;
	private final Painter painter;
	private final Scene.Writer writer = new Scene.Writer();
	private final Batches batches = new Batches();
	private long[] runs = new long[1024];
	private int[] regions = new int[1024];
	private int count;

	/** The last changed columns: x, z and the number of the change. */
	private final int[] changedX = new int[64], changedZ = new int[64];
	private int changes;
	private int answer;
	private int asked;

	Shadows(Grid grid, Painter painter) {
		this.grid = grid;
		this.painter = painter;
	}

	void changed(int x, int z) {
		changedX[changes & 63] = x;
		changedZ[changes & 63] = z;
		changes++;
	}

	int changes(double x, double z, double reach) {
		if (changes == asked) return answer;
		boolean near = changes - asked > 64;
		for (int i = asked; i < changes && !near; i++) {
			near = Math.abs((changedX[i & 63] << 4) + 8 - x) < reach && Math.abs((changedZ[i & 63] << 4) + 8 - z) < reach;
		}
		asked = changes;
		return near ? ++answer : answer;
	}

	int cast(int map, Layer layer, float[] m, double x, double y, double z, float lx, float ly, float lz) {
		int sides = 1 << Layer.NONE | 1 << (lx > 0 ? Layer.EAST : Layer.WEST) | 1 << (ly > 0 ? Layer.UP : Layer.DOWN) | 1 << (lz > 0 ? Layer.SOUTH : Layer.NORTH);
		count = 0;
		// half extents of a region and of a section in clip space (x and y rows of the matrix)
		float ax = Math.abs(m[0]), ay = Math.abs(m[4]), az = Math.abs(m[8]), bx = Math.abs(m[1]), by = Math.abs(m[5]), bz = Math.abs(m[9]);
		float regionX = ax * 65f + ay * 33f + az * 65f, regionY = bx * 65f + by * 33f + bz * 65f, sectionX = (ax + ay + az) * 9f, sectionY = (bx + by + bz) * 9f;
		for (int r = 0; r < grid.regions; r++) {
			int w = r * Grid.WORDS;
			if ((layer.has[w] | layer.has[w + 1] | layer.has[w + 2] | layer.has[w + 3]) == 0) continue;
			float ox = (float) ((grid.regionX[r] << 7) - x), oy = (float) (((grid.regionY[r] << 2) + grid.minY << 4) - y), oz = (float) ((grid.regionZ[r] << 7) - z);
			if (outside(m, ox + 64f, oy + 32f, oz + 64f, regionX, regionY)) continue;
			for (int i = 0; i < Grid.WORDS; i++) {
				for (long b = layer.has[w + i]; b != 0; b &= b - 1) {
					int s = Long.numberOfTrailingZeros(b);
					if (outside(m, ox + ((s & 7) << 4) + 8f, oy + (i << 4) + 8f, oz + ((s >> 3) << 4) + 8f, sectionX, sectionY)) continue;
					parts(layer, r, (w + i << 6) + s, sides);
				}
			}
		}
		if (count == 0) return 0;
		int list = Commands.SHADOWS + map;
		writer.start(null, painter.write(list, count), count, painter.gpu.indirect);
		batches.clear();
		for (int h = 0; h < layer.heaps.list.size(); h++) {
			int from = writer.n, region = -1;
			for (int i = 0; i < count; i++) {
				if (((int) (runs[i] >>> 32) & 255) != h) continue;
				if (!painter.gpu.indirect && regions[i] != region) {
					if (writer.n > from) batches.add(h, from, writer.n - from, region);
					from = writer.n;
					region = regions[i];
				}
				writer.put(runs[i], 0, regions[i]);
			}
			if (writer.n > from) batches.add(h, from, writer.n - from, region);
		}
		painter.written(list);
		painter.draw(layer, batches, list, grid, 0, batches.n);
		return batches.n;
	}

	/** The pieces of a section that show one of the sides; hidden ones in between are drawn along if they are short. */
	private void parts(Layer l, int r, int slot, int sides) {
		int at = l.base[slot], start = -1, end = 0;
		if (l.high[slot] < 0) sides = 127;
		long where = (l.high[slot] >>> 48 & 255) << 32;
		for (int g = 0; g < Layer.GROUPS; g++) {
			int n = l.quads(slot, g);
			if (n != 0 && (sides >>> g & 1) != 0) {
				if (start >= 0 && at - end > Layer.GAP) {
					run(r, start, end - start, where);
					start = at;
				} else if (start < 0) {
					start = at;
				}
				end = at + n;
			}
			at += n;
		}
		if (start >= 0) run(r, start, end - start, where);
	}

	private void run(int region, int from, int n, long where) {
		for (int m; n > 0; n -= m, from += m) {
			m = Math.min(n, Layer.MOST);
			run(region, (from & 0xFFFFFFFFL) | where | (long) m << 40);
		}
	}

	private void run(int region, long command) {
		if (count == runs.length) {
			runs = Arrays.copyOf(runs, count * 2);
			regions = Arrays.copyOf(regions, count * 2);
		}
		runs[count] = command;
		regions[count++] = region;
	}

	private static boolean outside(float[] m, float x, float y, float z, float ex, float ey) {
		float lx = m[0] * x + m[4] * y + m[8] * z + m[12], ly = m[1] * x + m[5] * y + m[9] * z + m[13];
		return Math.abs(lx) > 1f + ex || Math.abs(ly) > 1f + ey;
	}
}
