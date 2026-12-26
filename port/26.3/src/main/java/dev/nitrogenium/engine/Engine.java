package dev.nitrogenium.engine;

import com.mojang.renderpearl.api.commands.RenderPass;
import org.lwjgl.system.MemoryUtil;

import java.util.function.IntFunction;

/**
 * Draws the blocks of the world in place of the game. The main thread tells it where the camera is and what changed;
 * worker threads make the meshes, one more thread finds out what can be seen, and drawing a layer is a handful of calls.
 * <p>
 * A frame: {@link #begin} (camera, finished meshes, new work), {@link #arrange} (lists for this camera), then
 * {@link #draw} per layer.
 */
public final class Engine implements AutoCloseable {
	/** Settings that stay for the life of an engine. */
	public static final class Options {
		/** Layers in the order of their numbers: which are sorted, and which use the wide format. */
		public boolean[] sorted = {false, false, true};
		public Format[] formats = {Format.NARROW, Format.NARROW, Format.WIDE};
		public int threads = 2, threadPriority = Thread.NORM_PRIORITY - 1;
		public boolean indirect = true, mapped = true;
		/** Without {@link #indirect}: every command by itself instead of a list for each region. */
		public boolean single;
		/** Fewer hidden quads than this are drawn along rather than skipped with one more command. */
		public int gap = 12;
		/** Bytes of the first vertex buffer and of the biggest, and of the ring that feeds them. */
		public int firstHeap = 16 << 20, biggestHeap = 64 << 20, stream = 16 << 20;
		/** For tests: no reuse of what was found for another camera; time spent on the lists in {@link #updateNanos}. */
		public boolean exact, measure;
		/** How long a section that appears in the distance fades in, in milliseconds. */
		public int fade;
	}

	/** How one frame is seen. */
	public static final class View {
		public double x, y, z;
		/** Positions relative to the camera to clip space, column by column. */
		public final float[] matrix = new float[16];
		/** The camera is inside a solid block: nothing hides anything. */
		public boolean open;
		/** Blocks beyond this distance (in the plane) are hidden in the fog. */
		public float far = 1e6f;
		/** Milliseconds, only ever growing. */
		public long now;
	}

	private final Host host;
	private final Options options;
	public final Grid grid;
	private final Layer[] layers;
	private final Heaps[] heaps = new Heaps[3];
	private final Painter painter;
	private final Scene scene;
	private final Shadows shadows;
	private final Sight sight;
	private final Builders builders;

	private Occlusion.Result current;
	private boolean stirred = true;
	private int askedX, askedY, askedZ;
	private boolean askedOpen;
	private float askedFar;
	private int sx, sy, sz;
	private final View view = new View();
	private float frameMillis = 16f;
	private long lastFrame;

	/** Sections being made, and the most of them at once. */
	private int inFlight;
	private int nextInView, nextAnywhere;

	/** When a section appeared, for those that fade in; milliseconds since {@link #birth}. */
	private final int[] appeared;
	private final int[] regionFades;
	private long birth;
	private boolean fades;

	/** Translucent quads whose order depends on where the camera is. */
	private final Sorted[] sorted;
	private final long[] movable;
	private int movables;
	private double sortedX, sortedY, sortedZ;

	private static final class Sorted {
		float[] centers;
		float x, y, z;
		boolean busy;
	}

	/** For the statistics. */
	public int installed, dropped;
	public long searchNanos, updateNanos;
	private boolean closed;

	private final Grid.Listener listener = new Grid.Listener() {
		@Override
		public void leaves(int slot) {
			release(slot);
		}

		@Override
		public void enters(int x, int z) {
			column(x, z);
		}
	};

	/** @param hosts makes the host for a grid with so many slots */
	public Engine(IntFunction<Host> hosts, Options options, int distance, int minY, int height) {
		this.options = options;
		grid = new Grid(distance, minY, height);
		host = hosts.apply(grid.slots);
		Gpu gpu = new Gpu(options.indirect, options.mapped);
		painter = new Painter(gpu, grid, options.stream);
		painter.single = options.single;
		layers = new Layer[options.sorted.length];
		for (int i = 0; i < layers.length; i++) {
			// narrow, wide, wide and sorted: three kinds of buffers at most
			int kind = options.sorted[i] ? 2 : options.formats[i].ordinal();
			if (heaps[kind] == null) {
				Format f = options.formats[i];
				int first = Math.max(1024, options.firstHeap / f.quad), most = Math.max(first, options.biggestHeap / f.quad);
				if (kind == 2) first = Math.max(first, options.biggestHeap / 4 / f.quad);
				heaps[kind] = new Heaps(painter, f, options.sorted[i], first, most);
			}
			layers[i] = new Layer(i, options.sorted[i], heaps[kind], grid, options.gap);
		}
		painter.moved = () -> {
			if (heaps[2] != null) heaps[2].rebind();
		};
		scene = new Scene(grid, layers, painter);
		shadows = new Shadows(grid, painter);
		sight = new Sight(grid);
		builders = new Builders(host, Math.max(1, options.threads), options.threadPriority);
		appeared = new int[grid.slots];
		regionFades = new int[grid.regions];
		sorted = new Sorted[grid.slots];
		movable = new long[grid.regions * Grid.WORDS];
	}

	// ---- what the game tells ----

	/** A section must be made again. */
	public void dirty(int x, int y, int z, boolean byPlayer) {
		int s = grid.slot(x, y, z);
		if (s >= 0) grid.touch(s, byPlayer);
	}

	/** A chunk arrived, or its light did. */
	public void arrived(int x, int z) {
		for (int k = z - 1; k <= z + 1; k++) for (int i = x - 1; i <= x + 1; i++) if (grid.holds(i, k)) column(i, k);
	}

	/** A chunk is gone: around it nothing can be made. What is there stays until it is out of reach. */
	public void left(int x, int z) {
		for (int k = z - 1; k <= z + 1; k++) {
			for (int i = x - 1; i <= x + 1; i++) {
				if (!grid.holds(i, k) || host.ready(i, k)) continue;
				int column = grid.column(i, k);
				for (int y = 0; y < grid.height; y++) Grid.clear(grid.ready, grid.up(column, y));
			}
		}
	}

	private void column(int x, int z) {
		if (!host.ready(x, z)) return;
		int column = grid.column(x, z);
		for (int y = 0; y < grid.height; y++) {
			int s = grid.up(column, y);
			if (Grid.has(grid.ready, s)) continue;
			Grid.set(grid.ready, s);
			stirred = true;
			if (Grid.has(grid.built, s)) {
				grid.touch(s, false);
			} else if (host.empty(x, grid.minY + y, z)) {
				Grid.set(grid.built, s);
				Grid.clear(grid.dirty, s);
				grid.links[s] = Grid.OPEN;
			} else {
				Grid.set(grid.dirty, s);
			}
		}
	}

	/** All meshes must be made again; the old ones are gone at once. */
	public void clear() {
		grid.clearAll(listener);
		for (int z = grid.centerZ - grid.distance; z <= grid.centerZ + grid.distance; z++) {
			for (int x = grid.centerX - grid.distance; x <= grid.centerX + grid.distance; x++) if (grid.holds(x, z)) column(x, z);
		}
		stirred = true;
		scene.moved();
	}

	// ---- a frame ----

	public View view() {
		return view;
	}

	/** The camera ({@link #view}) is set: takes in finished meshes and hands out new work. */
	public void begin() {
		View v = view;
		painter.frame();
		long time = System.nanoTime();
		if (lastFrame != 0) frameMillis += (Math.min(100f, (time - lastFrame) / 1e6f) - frameMillis) * 0.1f;
		lastFrame = time;
		if (birth == 0) birth = v.now - 1_000_000;
		sx = (int) Math.floor(v.x) >> 4;
		sy = (int) Math.floor(v.y) >> 4;
		sz = (int) Math.floor(v.z) >> 4;
		builders.camera = new Host.Camera(v.x, v.y, v.z);
		if (sx != grid.centerX || sz != grid.centerZ || grid.epoch == 0) {
			grid.move(sx, sz, listener);
			painter.origins(grid);
			scene.moved();
			stirred = true;
		}
		look(0L);
		install(time);
		if (stirred || moved()) ask();
		hand();
	}

	private boolean moved() {
		View v = view;
		return sx != askedX || sy != askedY || sz != askedZ || v.open != askedOpen || Math.abs(v.far - askedFar) > 2f;
	}

	private void ask() {
		if (!sight.free()) return;
		View v = view;
		stirred = false;
		askedX = sx;
		askedY = sy;
		askedZ = sz;
		askedOpen = v.open;
		askedFar = v.far;
		sight.ask(sx, sy, sz, v.open, v.far);
	}

	/** Takes the newest answer to what can be seen. */
	private void look(long wait) {
		Occlusion.Result r = sight.take(wait);
		if (r == null) return;
		searchNanos = r.nanos;
		if (r.epoch != grid.epoch) { // slots have changed hands since
			sight.back(r);
			stirred = true;
			return;
		}
		if (current != null) sight.back(current);
		current = r;
		nextInView = nextAnywhere = 0;
		// sections that were out of sight when they changed may have to be made now
		for (int i = 0; i < grid.dirty.length; i++) if ((grid.dirty[i] & grid.built[i] & r.reach[i]) != 0) grid.regionDirty[i >> 2] = true;
	}

	/** Brings finished meshes to the GPU, for a part of the frame's time. */
	private void install(long start) {
		long most = (long) Math.max(400_000f, Math.min(4e6f, frameMillis * 1e6f * 0.12f));
		for (Mesh m; (m = builders.doneUrgent.poll()) != null; ) install(m);
		for (int i = 0; i < 4 || System.nanoTime() - start < most; i++) {
			Mesh m = builders.done.peek();
			// never more than the GPU can take without the frame waiting for it
			if (m == null || !painter.stream.fits(m.bytes())) break;
			install(builders.done.poll());
		}
		for (Builders.Sort s; (s = builders.sorted.poll()) != null; ) {
			Sorted o = sorted[s.slot];
			if (o != null && o == s.owner) {
				o.busy = false;
				o.x = s.x;
				o.y = s.y;
				o.z = s.z;
				for (Layer l : layers) if (l.sorted && l.orderRange[s.slot] != 0) painter.stream.copy(s.order, s.quads * 24L, painter.sortedIndices, l.order[s.slot] * 4L);
			}
			MemoryUtil.nmemFree(s.order);
		}
	}

	private void install(Mesh m) {
		inFlight--;
		int s = m.slot;
		if (m.error != null) throw new IllegalStateException("section " + m.x + " " + m.y + " " + m.z, m.error);
		if (grid.stamp[s] != m.stamp) {
			dropped++;
			m.free();
			return;
		}
		installed++;
		Grid.clear(grid.working, s);
		boolean was = Grid.has(grid.built, s), had = Grid.has(grid.content, s);
		drop(s);
		boolean any = false;
		int near = -1;
		for (int i = 0; i < m.parts.length; i++) {
			Mesh.Part p = m.parts[i];
			if (p == null) continue;
			Layer l = layers[i];
			// where the region's others are
			near = l.count[s >> 8] > 0 && l.heap[s >> 8] >= 0 ? l.heap[s >> 8] : near;
			long place = l.heaps.take(p.quads, near < l.heaps.list.size() ? near : -1);
			int heap = (int) (place >>> 32), range = (int) place;
			near = heap;
			Heaps.Heap h = l.heaps.list.get(heap);
			l.range[s] = range;
			l.base[s] = h.ranges.at(range);
			l.low[s] = p.low;
			l.high[s] = p.high | (long) heap << 48;
			Grid.set(l.has, s);
			painter.stream.copy(p.address, (long) p.quads * l.heaps.format.quad, h.buffer, (long) l.base[s] * l.heaps.format.quad);
			if (l.sorted) {
				if (p.order != 0) {
					int r = l.orderRange[s] = painter.takeSorted(p.quads);
					l.order[s] = painter.sortedRanges.at(r) * 6;
					painter.stream.copy(p.order, p.quads * 24L, painter.sortedIndices, l.order[s] * 4L);
					Sorted o = sorted[s] = new Sorted();
					o.centers = p.centers;
					o.x = m.sortX;
					o.y = m.sortY;
					o.z = m.sortZ;
					Grid.set(movable, s);
					movables++;
				} else {
					l.order[s] = 0;
				}
			}
			any = true;
		}
		if (any || m.payload != null) Grid.set(grid.content, s);
		if (m.payload != null) Grid.set(grid.entities, s);
		scene.sectionAnimations[s] = m.animations;
		Grid.set(grid.built, s);
		if (grid.links[s] != m.links || !was) {
			grid.links[s] = m.links;
			stirred = true;
		}
		if (any && !was && options.fade > 0 && !near(s)) {
			appeared[s] = (int) (view.now - birth);
			regionFades[s >> 8] = appeared[s] + options.fade;
			scene.fading[s >> 8] = true;
			fades = true;
		} else if (!was) {
			appeared[s] = Integer.MIN_VALUE / 2;
		}
		if (any || had) {
			scene.touch(s);
			shadows.changed(m.x, m.z);
		}
		m.free();
		host.installed(s, m.payload);
		host.shown(m.x, m.y, m.z, m.started);
	}

	/** Close to the camera sections appear at once. */
	private boolean near(int s) {
		int x = grid.x(s) - sx, y = grid.y(s) - sy, z = grid.z(s) - sz;
		return x * x + y * y + z * z <= 3;
	}

	/** Gives back what a section has on the GPU. */
	private void drop(int s) {
		if (Grid.has(grid.content, s)) {
			for (Layer l : layers) {
				if (!Grid.has(l.has, s)) continue;
				Grid.clear(l.has, s);
				l.heaps.give((int) (l.high[s] >>> 48) & 255, l.range[s]);
				if (l.sorted && l.orderRange[s] != 0) {
					painter.sortedRanges.give(l.orderRange[s]);
					l.orderRange[s] = 0;
				}
			}
			scene.touch(s);
		}
		if (sorted[s] != null) {
			sorted[s] = null;
			Grid.clear(movable, s);
			movables--;
		}
		Grid.clear(grid.content, s);
		Grid.clear(grid.entities, s);
		scene.sectionAnimations[s] = 0;
	}

	private void release(int s) {
		boolean told = Grid.has(grid.entities, s);
		drop(s);
		if (told) host.installed(s, null);
	}

	/** Threads that may build at the same time. */
	public void builders(int count) {
		builders.limit(count);
	}

	/** Sections in the picture that are not there yet or are being made. */
	public int missing() {
		return (current == null ? 0 : current.missingCount) + inFlight;
	}

	/** Gives the workers something to do: what the player changed, what is in the picture, then the rest, each near to far. */
	private void hand() {
		for (int r = 0; r < grid.regions; r++) if (grid.regionDirty[r]) changed(r);
		int most = builders.count() * Math.max(4, (int) (Math.min(frameMillis, 50f) * 3f));
		if (current == null || inFlight >= most) return;
		int[] list = current.missing;
		int n = current.missingCount;
		if (!scene.cone.holds(view.matrix, view.x, view.y, view.z)) nextInView = 0;
		for (; nextInView < n && inFlight < most; nextInView++) {
			int s = list[nextInView];
			if (wanted(s) && inView(s)) make(s, false);
		}
		if (nextInView < n) return;
		// behind the camera: only as much as keeps the workers busy
		for (; nextAnywhere < n && inFlight < most / 2; nextAnywhere++) {
			int s = list[nextAnywhere];
			if (wanted(s)) make(s, false);
		}
	}

	private boolean wanted(int s) {
		long bit = 1L << s;
		int w = s >> 6;
		return (grid.ready[w] & ~grid.built[w] & ~grid.working[w] & bit) != 0;
	}

	private boolean inView(int s) {
		return scene.cone.sees((float) ((grid.x(s) << 4) + 8 - view.x), (float) ((grid.y(s) << 4) + 8 - view.y), (float) ((grid.z(s) << 4) + 8 - view.z), 9f);
	}

	/** Sections of a region that have a mesh, but an old one. */
	private void changed(int r) {
		boolean left = false;
		for (int w = r * Grid.WORDS, end = w + Grid.WORDS; w < end; w++) {
			long d = grid.dirty[w] & grid.ready[w] & grid.built[w] & ~grid.working[w];
			if (current != null) d &= current.reach[w] | grid.urgent[w];
			for (; d != 0; d &= d - 1) make(w << 6 | Long.numberOfTrailingZeros(d), Grid.has(grid.urgent, w << 6 | Long.numberOfTrailingZeros(d)) || near(w << 6 | Long.numberOfTrailingZeros(d)));
			if ((grid.dirty[w] & grid.working[w]) != 0) left = true;
		}
		grid.regionDirty[r] = left;
	}

	private void make(int s, boolean urgent) {
		int x = grid.x(s), y = grid.y(s), z = grid.z(s);
		Grid.clear(grid.dirty, s);
		Grid.clear(grid.urgent, s);
		if (host.empty(x, y, z)) {
			boolean had = Grid.has(grid.entities, s);
			drop(s);
			if (had) host.installed(s, null);
			Grid.set(grid.built, s);
			if (grid.links[s] != Grid.OPEN) {
				grid.links[s] = Grid.OPEN;
				stirred = true;
			}
			return;
		}
		Grid.set(grid.working, s);
		inFlight++;
		builders.build(new Mesh(s, grid.stamp[s], x, y, z, urgent, layers.length), host.prepare(x, y, z));
	}

	/**
	 * Puts the draw lists together for the camera of {@link #begin}. If the camera has just entered another section,
	 * waits a moment for the answer to what can be seen from there.
	 */
	public void arrange() {
		if (sight.busy() && (current == null || current.x != sx || current.y != sy || current.z != sz)) look(1_500_000L);
		else look(0L);
		if (fades) fade();
		// many frames per second: a slightly wider picture serves several of them
		boolean fast = frameMillis < 6f && !options.exact;
		long t = options.measure ? System.nanoTime() : 0;
		scene.update(view.matrix, view.x, view.y, view.z, current, fast ? 0.05f : 0f, fast ? 1.5f : 0f);
		if (options.measure) updateNanos += System.nanoTime() - t;
		if (movables > 0) resort();
		painter.calls = 0;
	}

	private void fade() {
		int now = (int) (view.now - birth);
		boolean any = false;
		for (int r = 0; r < regionFades.length; r++) {
			if (!scene.fading[r]) continue;
			if (now >= regionFades[r]) {
				scene.fading[r] = false;
				scene.touch(r << 8);
			} else {
				any = true;
			}
		}
		fades = any;
	}

	/** 0 to 1: how far a section has faded in. */
	public float shown(int slot, long now) {
		if (options.fade <= 0 || !scene.fading[slot >> 8]) return 1f;
		return Math.clamp((now - birth - appeared[slot]) / (float) options.fade, 0f, 1f);
	}

	/** Sorts translucent quads again where the camera has moved enough to tell. */
	private void resort() {
		View v = view;
		double mx = v.x - sortedX, my = v.y - sortedY, mz = v.z - sortedZ;
		if (mx * mx + my * my + mz * mz < 0.04 && !stirred) return;
		sortedX = v.x;
		sortedY = v.y;
		sortedZ = v.z;
		int budget = 24;
		for (int i = 0; i < scene.visibleCount && budget > 0; i++) {
			int r = scene.visible[i];
			for (int w = r * Grid.WORDS, end = w + Grid.WORDS; w < end; w++) {
				for (long m = movable[w] & scene.seen[w]; m != 0; m &= m - 1) {
					int s = w << 6 | Long.numberOfTrailingZeros(m);
					Sorted o = sorted[s];
					if (o.busy) continue;
					float x = (float) (v.x - (grid.x(s) << 4)), y = (float) (v.y - (grid.y(s) << 4)), z = (float) (v.z - (grid.z(s) << 4));
					float dx = x - o.x, dy = y - o.y, dz = z - o.z, ex = x - 8f, ey = y - 8f, ez = z - 8f;
					float far = Math.max(0f, ex * ex + ey * ey + ez * ez - 200f);
					if (dx * dx + dy * dy + dz * dz < Math.max(0.2f, far * 0.0064f)) continue;
					Builders.Sort job = new Builders.Sort();
					job.slot = s;
					job.owner = o;
					job.centers = o.centers;
					job.quads = o.centers.length / 3;
					job.x = x;
					job.y = y;
					job.z = z;
					o.busy = true;
					builders.sort(job);
					budget--;
				}
			}
		}
		if (budget <= 0) sortedX = 1e9; // the rest next time
	}

	/** Binds the shader of a layer. */
	public interface Programs {
		/** @param fading whether the sections of a region come with {@code neFade}; its location, or -1 */
		int use(int layer, boolean fading);
	}

	/** The pass of the game that the next layers go into; null when it ends. */
	public void into(RenderPass pass) {
		painter.pass = pass;
	}

	/** Whether there is anything to draw in a layer. */
	public boolean any(int layer) {
		return layers[layer].batches.n > 0;
	}

	/** Draws a layer into the bound framebuffer. The caller has set depth test, blending and textures. */
	public void draw(int layer, Programs programs) {
		Layer l = layers[layer];
		Batches b = l.batches;
		if (b.n == 0) return;
		int mode = -1, at = -1;
		for (int i = 0; i < b.n; ) {
			if (fading(b, i)) {
				if (mode != 1) at = programs.use(layer, true);
				mode = 1;
				faded(l, i++, at);
				continue;
			}
			int end = i + 1;
			while (end < b.n && !fading(b, end)) end++;
			if (mode != 0) programs.use(layer, false);
			mode = 0;
			painter.draw(l, grid, i, end);
			i = end;
		}
	}

	private boolean fading(Batches b, int i) {
		return b.region[i] >= 0 && scene.fading[b.region[i]];
	}

	private final long fadeValues = MemoryUtil.nmemAllocChecked(256);

	private void faded(Layer l, int i, int at) {
		if (at >= 0) {
			int first = l.batches.region[i] << 8;
			for (int s = 0; s < 256; s++) {
				MemoryUtil.memPutByte(fadeValues + s, (byte) (Grid.has(l.has, first + s) ? Math.round(shown(first + s, view.now) * 255f) : 0));
			}
			painter.fades(at, fadeValues);
		}
		painter.draw(l, grid, i, i + 1);
	}

	/**
	 * Draws the sections in a box seen from the light into the bound depth map, with the program in use. All of them are
	 * drawn, also those the camera cannot see, but only their sides that face the light.
	 *
	 * @param map    number of the map: each keeps its commands in a buffer of its own
	 * @param clip   positions relative to (x, y, z) to clip space, without perspective
	 * @param light  direction to the light
	 */
	public int cast(int map, int layer, float[] clip, double x, double y, double z, float lightX, float lightY, float lightZ) {
		return shadows.cast(map, layers[layer], clip, x, y, z, lightX, lightY, lightZ);
	}

	/** Counts changes of meshes near a place: a shadow map drawn before is old. */
	public int changes(double x, double z, double reach) {
		return shadows.changes(x, z, reach);
	}

	// ---- questions ----

	/** Whether the section with this coordinates has a mesh that is (almost) shown. */
	public boolean shows(int x, int y, int z) {
		int s = grid.slot(x, y, z);
		return s >= 0 && Grid.has(grid.built, s) && shown(s, view.now) >= 0.3f;
	}

	/** Whether anything in this section can be seen from where the camera is; true if it is not known. */
	public boolean reachable(int x, int y, int z) {
		int s = grid.slot(x, y, z);
		return s < 0 || current == null || Grid.has(current.reach, s);
	}

	/** Every section in the picture that has block entities. */
	public interface Columns {
		void set(int x, int z, boolean drawn);
	}

	/** For every column in reach whose neighbours are there: whether everything of it that can be seen has been made. */
	public void columns(Columns to) {
		Grid g = grid;
		int plane = g.across * g.across;
		for (int c = 0; c < plane; c++) {
			long ready = 0, missing = 0;
			for (int l = 0; l < g.layers; l++) {
				int w = (c + l * plane) * Grid.WORDS;
				for (int y = 0; y < Grid.WORDS; y++) {
					long r = g.ready[w + y];
					ready |= r;
					missing |= r & ~g.built[w + y] & (current == null ? -1L : current.reach[w + y]);
				}
			}
			for (long m = ready; m != 0; m &= m - 1) {
				int b = Long.numberOfTrailingZeros(m), x = (g.regionX[c] << 3) + (b & 7), z = (g.regionZ[c] << 3) + (b >> 3);
				if (g.holds(x, z)) to.set(x, z, (missing >>> b & 1) == 0);
			}
		}
	}

	public interface Visitor {
		void visit(int slot);
	}

	public void entities(Visitor v) {
		for (int i = 0; i < scene.visibleCount; i++) {
			int r = scene.visible[i];
			for (int w = r * Grid.WORDS, end = w + Grid.WORDS; w < end; w++) {
				for (long m = grid.entities[w] & scene.seen[w]; m != 0; m &= m - 1) {
					int s = w << 6 | Long.numberOfTrailingZeros(m);
					if (inView(s) && shown(s, view.now) >= 0.3f) v.visit(s);
				}
			}
		}
	}

	/** Animated textures in the picture, one bit each. */
	public long animations() {
		return scene.animations;
	}

	/** Nothing is being made, and nothing that can be seen is missing. */
	public boolean idle() {
		if (inFlight > 0 || current == null || stirred || sight.busy()) return false;
		for (int i = 0; i < current.missingCount; i++) if (wanted(current.missing[i])) return false;
		return true;
	}

	public int sections() {
		return scene.sections;
	}

	public int visibleSections() {
		return current == null ? 0 : current.seen;
	}

	public int commands() {
		return scene.commandCount;
	}

	public int calls() {
		return painter.calls;
	}

	public long quads() {
		long n = 0;
		for (Layer l : layers) n += l.batches.n == 0 ? 0 : l.quads;
		return n;
	}

	public int working() {
		return inFlight;
	}

	/** Bytes on the GPU, and of them in use. */
	public long[] bytes() {
		long[] sum = new long[2];
		for (Heaps h : heaps) {
			if (h == null) continue;
			long[] b = h.bytes();
			sum[0] += b[0];
			sum[1] += b[1];
		}
		return sum;
	}

	/** What is known about a section, for a bug report. */
	public String state(int x, int y, int z) {
		int s = grid.slot(x, y, z);
		if (s < 0) return "out of reach";
		return (Grid.has(grid.ready, s) ? "ready " : "") + (Grid.has(grid.built, s) ? "built " : "") + (Grid.has(grid.dirty, s) ? "dirty " : "") + (Grid.has(grid.working, s) ? "working " : "")
				+ (Grid.has(grid.content, s) ? "content " : "") + (current != null && Grid.has(current.reach, s) ? "reached " : "") + (Grid.has(scene.seen, s) ? "seen " : "") + Long.toHexString(grid.links[s]);
	}

	/** One line for a bug report. */
	public String state() {
		return "installed " + installed + ", dropped " + dropped + ", making " + inFlight + ", waiting " + builders.waiting() + ", finished " + builders.done.size() + "+" + builders.doneUrgent.size() + ", stirred " + stirred
				+ ", searching " + sight.busy() + ", missing " + (current == null ? -1 : current.missingCount) + ", threads " + builders.states();
	}

	public String gpu() {
		return painter.gpu.toString();
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		builders.close();
		sight.close();
		for (Heaps h : heaps) if (h != null) h.close();
		painter.close();
		MemoryUtil.nmemFree(fadeValues);
	}
}
