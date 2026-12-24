package dev.nitrogenium.engine;

import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * What is drawn: of the sections one can see from the camera's section ({@link Occlusion}) those in front of the
 * camera, as draw commands. Works region by region and keeps what it found: as long as the camera stays in its section
 * and its cone holds, a frame costs nothing here; and otherwise only the regions at the edge of the picture change.
 */
final class Scene {
	/** Half the size of a region and of a section; models may stand out by a block. */
	private static final float RX = 65f, RY = 33f, RZ = 65f, S = 9f;

	private final Grid grid;
	private final Layer[] layers;
	private final Painter painter;
	final Cone cone = new Cone();

	/** Sections in the picture, as a mask. */
	final long[] seen;
	/** Regions near to far, and those of them with something to draw. */
	private final int[] order, bucket;
	final int[] visible;
	int visibleCount;
	/** The camera's place seen from each region when its commands were written, and whether its meshes changed since. */
	private final int[] key;
	private final boolean[] stale;
	private boolean anyStale = true;
	/** Regions with sections that are still fading in. */
	final boolean[] fading;
	private final boolean[] wasFading;

	private Occlusion.Result sight;
	private int cx = Integer.MIN_VALUE, cy, cz, orderX = Integer.MIN_VALUE, orderY, orderZ;
	/** Animated textures of the sections in the picture. */
	long animations;
	final long[] sectionAnimations;
	private final long[] regionAnimations;
	int sections, commandCount, rebuilt;

	private static final byte[][] NEAR = new byte[256][];

	Scene(Grid grid, Layer[] layers, Painter painter) {
		this.grid = grid;
		this.layers = layers;
		this.painter = painter;
		seen = new long[grid.regions * Grid.WORDS];
		order = new int[grid.regions];
		visible = new int[grid.regions];
		key = new int[grid.regions];
		Arrays.fill(key, Integer.MIN_VALUE);
		stale = new boolean[grid.regions];
		fading = new boolean[grid.regions];
		wasFading = new boolean[grid.regions];
		bucket = new int[2 * grid.across + grid.layers + 256];
		sectionAnimations = new long[grid.slots];
		regionAnimations = new long[grid.regions];
	}

	/** The meshes of a section changed. */
	void touch(int slot) {
		stale[slot >> 8] = true;
		anyStale = true;
	}

	/** Regions have moved: everything is looked at again. */
	void moved() {
		orderX = Integer.MIN_VALUE;
		anyStale = true;
		cone.forget();
	}

	/**
	 * Brings the lists up to this frame's camera. {@code matrix} turns positions relative to the camera into clip space.
	 *
	 * @param slackAngle  the picture may be taken this much wider (radians)...
	 * @param slackBlocks ...and seen from this much further back, to be used again by the next frames
	 * @return whether anything changed
	 */
	boolean update(float[] matrix, double x, double y, double z, Occlusion.Result sight, float slackAngle, float slackBlocks) {
		boolean holds = cone.holds(matrix, x, y, z);
		int sx = (int) Math.floor(x) >> 4, sy = (int) Math.floor(y) >> 4, sz = (int) Math.floor(z) >> 4;
		boolean sameSection = sx == cx && sy == cy && sz == cz;
		if (holds && sameSection && sight == this.sight && !anyStale) return false;
		if (!holds) cone.aim(x, y, z, slackAngle, slackBlocks);
		cx = sx;
		cy = sy;
		cz = sz;
		this.sight = sight;
		anyStale = false;
		boolean changed = sort();
		int n = 0;
		if (sight != null) {
			for (int i = 0; i < order.length; i++) {
				int r = order[i];
				boolean was = seen(r);
				boolean moved = cull(r, sight.reach);
				boolean is = seen(r);
				if (is) {
					int k = Math.clamp(sx - (grid.regionX[r] << 3), -1, 8) + 1 | Math.clamp(sy - grid.minY - (grid.regionY[r] << 2), -1, 4) + 1 << 4
							| Math.clamp(sz - (grid.regionZ[r] << 3), -1, 8) + 1 << 8;
					if (moved || stale[r] || k != key[r]) {
						list(r, k);
						changed = true;
					}
					visible[n++] = r;
				}
				stale[r] = false;
				if (was != is || fading[r] != wasFading[r]) changed = true;
				wasFading[r] = fading[r];
			}
		}
		if (n != visibleCount) changed = true;
		visibleCount = n;
		if (changed) join();
		return changed;
	}

	private boolean seen(int r) {
		int w = r * Grid.WORDS;
		return (seen[w] | seen[w + 1] | seen[w + 2] | seen[w + 3]) != 0;
	}

	/** Regions by their distance in regions, summed over the axes: no nearer one can lie behind a farther one. */
	private boolean sort() {
		int x = cx >> 3, y = Math.floorDiv(cy - grid.minY, 4), z = cz >> 3;
		if (x == orderX && y == orderY && z == orderZ) return false;
		orderX = x;
		orderY = y;
		orderZ = z;
		int away = y < 0 ? -y : y >= grid.layers ? y - grid.layers + 1 : 0;
		Arrays.fill(bucket, 0);
		int last = bucket.length - 1;
		for (int r = 0; r < order.length; r++) bucket[Math.min(last, distance(r, x, y, z) - away + 1)]++;
		for (int i = 1; i <= last; i++) bucket[i] += bucket[i - 1];
		for (int r = 0; r < order.length; r++) order[bucket[Math.min(last, distance(r, x, y, z) - away + 1) - 1]++] = r;
		return true;
	}

	private int distance(int r, int x, int y, int z) {
		return Math.min(100, Math.abs(grid.regionX[r] - x)) + Math.min(100, Math.abs(grid.regionY[r] - y)) + Math.min(100, Math.abs(grid.regionZ[r] - z));
	}

	/** Finds the region's sections in the picture; whether they are others than before. */
	private boolean cull(int r, long[] reach) {
		int w = r * Grid.WORDS;
		long[] content = grid.content, seen = this.seen;
		long a = reach[w] & content[w], b = reach[w + 1] & content[w + 1], c = reach[w + 2] & content[w + 2], d = reach[w + 3] & content[w + 3];
		if ((a | b | c | d) != 0) {
			float ox = (float) ((grid.regionX[r] << 7) - cone.x), oy = (float) (((grid.regionY[r] << 2) + grid.minY << 4) - cone.y), oz = (float) ((grid.regionZ[r] << 7) - cone.z);
			for (int i = 0; i < Cone.PLANES; i++) {
				float pa = cone.a[i], pb = cone.b[i], pc = cone.c[i], pd = cone.d[i];
				float at = pa * (ox + 64f) + pb * (oy + 32f) + pc * (oz + 64f) + pd;
				float ax = Math.abs(pa), ay = Math.abs(pb), az = Math.abs(pc), extent = ax * RX + ay * RY + az * RZ;
				if (at >= extent) continue; // all of it is on the right side
				if (at < -extent) {
					a = b = c = d = 0;
					break;
				}
				float base = pa * (ox + 8f) + pb * (oy + 8f) + pc * (oz + 8f) + pd + (ax + ay + az) * S;
				float stepX = pa * 16f, stepY = pb * 16f, stepZ = pc * 16f;
				a = side(a, base, stepX, stepZ);
				b = side(b, base + stepY, stepX, stepZ);
				c = side(c, base + 2f * stepY, stepX, stepZ);
				d = side(d, base + 3f * stepY, stepX, stepZ);
				if ((a | b | c | d) == 0) break;
			}
		}
		if (seen[w] == a && seen[w + 1] == b && seen[w + 2] == c && seen[w + 3] == d) return false;
		seen[w] = a;
		seen[w + 1] = b;
		seen[w + 2] = c;
		seen[w + 3] = d;
		return true;
	}

	/** Takes out of a layer of 8 x 8 sections those behind a plane. */
	private static long side(long mask, float base, float stepX, float stepZ) {
		if (mask == 0) return 0;
		for (int z = 0; z < 8; z++) {
			long row = mask >>> (z << 3) & 255L;
			if (row == 0) continue;
			float at = base + z * stepZ;
			int keep = 0;
			for (int x = 0; x < 8; x++) if (at + x * stepX >= 0f) keep |= 1 << x;
			if (keep != 255) mask &= ~((long) (~keep & 255) << (z << 3));
		}
		return mask;
	}

	/** Writes the commands of a region. {@code k}: where the camera is, seen from it. */
	private void list(int r, int k) {
		key[r] = k;
		rebuilt++;
		int kx = (k & 15) - 1, ky = (k >> 4 & 15) - 1, kz = (k >> 8 & 15) - 1;
		byte[] near = near(Math.clamp(kx, 0, 7), Math.clamp(ky, 0, 3), Math.clamp(kz, 0, 7));
		for (Layer l : layers) l.count[r] = 0;
		int w = r * Grid.WORDS, first = r << 8;
		long animations = 0;
		for (int i = 0; i < 256; i++) {
			int s = near[i] & 255;
			if ((seen[w + (s >> 6)] >>> s & 1L) == 0) continue;
			int x = s & 7, y = s >> 6, z = s >> 3 & 7, slot = first + s;
			animations |= sectionAnimations[slot];
			int sides = 1 << Layer.NONE | (kx >= x ? 1 << Layer.EAST : 0) | (kx <= x ? 1 << Layer.WEST : 0) | (ky >= y ? 1 << Layer.UP : 0)
					| (ky <= y ? 1 << Layer.DOWN : 0) | (kz >= z ? 1 << Layer.SOUTH : 0) | (kz <= z ? 1 << Layer.NORTH : 0);
			for (Layer l : layers) if (!l.sorted && Grid.has(l.has, slot)) l.add(r, slot, sides);
		}
		regionAnimations[r] = animations;
		for (Layer l : layers) {
			if (!l.sorted) continue;
			long any = 0;
			for (int i = 0; i < Grid.WORDS; i++) any |= l.has[w + i] & seen[w + i];
			if (any == 0) continue;
			for (int i = 255; i >= 0; i--) {
				int s = near[i] & 255;
				if ((l.has[w + (s >> 6)] & seen[w + (s >> 6)]) >>> s << 63 != 0) l.add(r, first + s, 0);
			}
		}
	}

	/** The sections of a region by their distance to one of them. */
	private static byte[] near(int x, int y, int z) {
		int at = y << 6 | z << 3 | x;
		byte[] n = NEAR[at];
		if (n != null) return n;
		n = new byte[256];
		int c = 0;
		for (int d = 0; d <= 17; d++) {
			for (int s = 0; s < 256; s++) {
				if (Math.abs((s & 7) - x) + Math.abs((s >> 6) - y) + Math.abs((s >> 3 & 7) - z) == d) n[c++] = (byte) s;
			}
		}
		NEAR[at] = n;
		return n;
	}

	/** Puts the commands of all regions in the picture together, as few batches as possible. */
	private void join() {
		sections = commandCount = 0;
		animations = 0;
		for (int i = 0; i < visibleCount; i++) {
			int r = visible[i], w = r * Grid.WORDS;
			animations |= regionAnimations[r];
			sections += Long.bitCount(seen[w]) + Long.bitCount(seen[w + 1]) + Long.bitCount(seen[w + 2]) + Long.bitCount(seen[w + 3]);
		}
		for (Layer l : layers) {
			int n = 0;
			for (int i = 0; i < visibleCount; i++) n += l.count[visible[i]];
			commandCount += n;
			l.batches.clear();
			l.quads = 0;
			if (n == 0) continue;
			Writer out = writer;
			out.start(l, painter.write(l.id, n), n, painter.gpu.indirect);
			if (l.sorted) joinSorted(l, out);
			else joinPlain(l, out);
			l.quads = out.quads;
			painter.written(l.id);
		}
	}

	private void joinPlain(Layer l, Writer out) {
		if (painter.gpu.indirect) {
			// one call per heap for everything that is not fading in
			for (int h = 0; h < l.heaps.list.size(); h++) {
				int from = out.n;
				for (int i = 0; i < visibleCount; i++) {
					int r = visible[i];
					if (!fading[r] && l.count[r] != 0 && (l.heap[r] == h || l.heap[r] == -1)) out.region(r, h);
				}
				if (out.n > from) l.batches.add(h, from, out.n - from, -1);
			}
		} else {
			for (int i = 0; i < visibleCount; i++) if (!fading[visible[i]]) single(l, visible[i], out);
		}
		for (int i = 0; i < visibleCount; i++) if (fading[visible[i]]) single(l, visible[i], out);
	}

	private void single(Layer l, int r, Writer out) {
		if (l.count[r] == 0) return;
		for (int h = l.heap[r] < 0 ? 0 : l.heap[r], end = l.heap[r] < 0 ? l.heaps.list.size() - 1 : h; h <= end; h++) {
			int from = out.n;
			out.region(r, h);
			if (out.n > from) l.batches.add(h, from, out.n - from, r);
		}
	}

	/** Far to near, so a batch ends where the heap changes. */
	private void joinSorted(Layer l, Writer out) {
		boolean many = painter.gpu.indirect;
		int heap = -1, from = 0, region = -1;
		for (int i = visibleCount - 1; i >= 0; i--) {
			int r = visible[i], n = l.count[r];
			if (n == 0) continue;
			boolean alone = !many || fading[r];
			long[] list = l.commands[r];
			int[] firsts = l.firsts[r];
			for (int c = 0; c < n; c++) {
				int h = (int) (list[c] >>> 32) & 255, wants = alone ? r : -1;
				if (h != heap || wants != region) {
					if (out.n > from) l.batches.add(heap, from, out.n - from, region);
					from = out.n;
					heap = h;
					region = wants;
				}
				out.put(list[c], firsts[c], r);
			}
		}
		if (out.n > from) l.batches.add(heap, from, out.n - from, region);
	}

	private final Writer writer = new Writer();

	/** Writes commands in the form {@link Commands} describes. */
	static final class Writer {
		private Layer layer;
		private long at, pointers, counts, bases;
		private boolean indirect;
		long quads;
		int n;

		void start(Layer layer, long at, int size, boolean indirect) {
			this.layer = layer;
			this.at = at;
			this.indirect = indirect;
			pointers = at;
			counts = at + size * 8L;
			bases = at + size * 12L;
			n = 0;
			quads = 0;
		}

		/** The region's commands that draw from one heap. */
		void region(int r, int heap) {
			long[] list = layer.commands[r];
			int c = layer.count[r];
			boolean all = layer.heap[r] == heap;
			for (int i = 0; i < c; i++) if (all || ((int) (list[i] >>> 32) & 255) == heap) put(list[i], 0, r);
		}

		void put(long command, int first, int r) {
			int indices = (int) (command >>> 40) * 6, base = (int) command * 4, i = n++;
			quads += command >>> 40;
			if (indirect) {
				long p = at + i * 20L;
				MemoryUtil.memPutInt(p, indices);
				MemoryUtil.memPutInt(p + 4, 1);
				MemoryUtil.memPutInt(p + 8, first);
				MemoryUtil.memPutInt(p + 12, base);
				MemoryUtil.memPutInt(p + 16, r);
			} else {
				MemoryUtil.memPutLong(pointers + i * 8L, first * 4L);
				MemoryUtil.memPutInt(counts + i * 4L, indices);
				MemoryUtil.memPutInt(bases + i * 4L, base);
			}
		}
	}
}
