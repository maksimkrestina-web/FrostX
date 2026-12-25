package dev.nitrogenium.far;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.mesh.Swatch;
import org.joml.FrustumIntersection;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The shapes of the remembered world on the GPU, and which of them make up a picture. The world is a tree: a field that would
 * look too coarse is replaced by its four finer ones as soon as all of them are there, so there is never a hole. Shared by the
 * 3D map and the far world. Render thread.
 */
final class Nodes {
	static final int MOST = 1500;
	/** How long one level of detail turns into another, in milliseconds. */
	private static final long TURNING = 300;
	/** Pictures that are made side by side, each with a choice of its own. */
	static final int WORLD = 0, MAP = 1, SMALL = 2, VIEWS = 3;

	/** What a node is in one of the pictures: how far, whether it can be seen, whether a part of it is drawn by the game already. */
	static final class Seat {
		float distance;
		boolean seen, partly;
		/** Picture it was last part of; since when it appears or goes, 0 if it does not. */
		long drawn;
		long comes, goes;
	}

	static final class Node {
		final int level, x, z;
		GpuBuffer solid, water, thin;
		int solidCount, waterCount, thinCount, bytes;
		/** Quads of {@link #thin} that are plants, they come first; what has been asked for ({@link Shell#PLANTS}, {@link Shell#SHAPES}). */
		int plantCount, made;
		int[] ends;
		int low, high;
		/** Null until it is there for the first time. */
		short[] heights;
		boolean stale = true, waiting;
		long used, again;
		private final Seat[] seats = new Seat[VIEWS];

		Node(int level, int x, int z) {
			this.level = level;
			this.x = x;
			this.z = z;
		}

		/** In the picture that is being made. */
		Seat in() {
			Seat s = seats[view];
			return s != null ? s : (seats[view] = new Seat());
		}

		boolean ready() {
			return heights != null;
		}

		boolean empty() {
			return solidCount + waterCount + thinCount == 0;
		}

		void free() {
			for (GpuBuffer b : new GpuBuffer[]{solid, water, thin}) if (b != null) b.close();
			solid = water = thin = null;
			solidCount = waterCount = thinCount = plantCount = 0;
		}
	}

	/** What a picture is made for. */
	static final class Look {
		/** {@link #WORLD}, {@link #MAP} or {@link #SMALL}. */
		final int view;
		double x, y, z;
		final FrustumIntersection cone = new FrustumIntersection();
		/** Points of the screen a thing of size 1 covers at distance 1; points a column may cover. */
		float focal, coarse;
		/** Blocks one can see; only sideways if {@link #cover} is set. */
		float far;
		/** Null: everything is shown. */
		Cover cover;
		/** Also makes what is behind the camera, so that nothing is missing when it turns. */
		boolean around;
		boolean smooth;
		/** Bytes of shapes. */
		long budget;
		/** Plants and fences it shows, and up to which distance. */
		int things;
		float thin;

		Look(int view) {
			this.view = view;
		}
	}

	private record Made(Node node, Shell.Mesh mesh, int session, int things) {
	}

	/** The lists of one picture, and the numbers of its last two frames. */
	private static final class Scene {
		final List<Node> wanted = new ArrayList<>(), drawn = new ArrayList<>(), going = new ArrayList<>(), before = new ArrayList<>();
		long now, last;
	}

	private static final Scene[] SCENES = {new Scene(), new Scene(), new Scene()};
	private static int view;

	private static final Map<Long, Node> ALL = new HashMap<>();
	private static final ConcurrentLinkedQueue<Made> MADE = new ConcurrentLinkedQueue<>();
	private static final AtomicInteger MAKING = new AtomicInteger();
	private static List<Node> WANTED = SCENES[0].wanted;
	/** The picture, near before far; what it has just replaced. */
	static List<Node> DRAWN = SCENES[0].drawn, GOING = SCENES[0].going;
	private static List<Node> BEFORE = SCENES[0].before;
	private static final ThreadLocal<Shell> SHELL = ThreadLocal.withInitial(Shell::new);
	private static ExecutorService makers;
	private static int session, pictures, cut = 9999;
	private static boolean plain;
	private static long frame = 1, held;
	private static Look look;

	private Nodes() {
	}

	/** Another world, other textures. */
	static void forget() {
		session++;
		for (Node n : ALL.values()) n.free();
		ALL.clear();
		for (Scene s : SCENES) {
			s.drawn.clear();
			s.going.clear();
			s.before.clear();
			s.wanted.clear();
		}
		held = 0;
	}

	/** Under a roof of bedrock: what is above that height is taken off. */
	static void cut(int y) {
		if (cut == y) return;
		cut = y;
		for (Node n : ALL.values()) n.stale = true;
	}

	private static Node node(int level, int x, int z, boolean seen, float distance) {
		long k = Store.key(level, x, z);
		Node n = ALL.get(k);
		if (n == null) ALL.put(k, n = new Node(level, x, z));
		n.used = frame;
		Seat in = n.in();
		in.seen = seen;
		in.distance = distance;
		if (level == 0 && (look.things & ~n.made) != 0 && n.ready() && distance < look.thin) n.stale = true;
		if (n.stale) WANTED.add(n);
		return n;
	}

	private static double beyond(double a, double size) {
		return Math.max(0, Math.max(a, -a - size));
	}

	/** How far the nearest point of a field is; heights nobody knows yet are guessed. */
	private static float distance(int level, int x, int z, Node n) {
		Look v = look;
		double s = Field.N << level, dx = beyond(x * s - v.x, s), dz = beyond(z * s - v.z, s);
		if (v.cover != null) return (float) Math.sqrt(dx * dx + dz * dz);
		boolean known = n != null && n.ready() && !n.empty();
		double low = known ? n.low : -64, high = known ? n.high : 320, dy = beyond(low - v.y, high - low);
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static boolean seen(int level, int x, int z, Node n) {
		Look v = look;
		double s = Field.N << level, x0 = x * s - v.x, z0 = z * s - v.z;
		boolean known = n != null && n.ready() && !n.empty();
		return v.cone.testAab((float) x0, (float) ((known ? n.low : -64) - v.y), (float) z0, (float) (x0 + s), (float) ((known ? n.high + 1 : 320) - v.y), (float) (z0 + s));
	}

	private static void visit(Node n) {
		Look v = look;
		boolean edge = v.cover != null && v.cover.touches(n.level, n.x, n.z);
		Seat in = n.in();
		in.partly = edge;
		if (n.level > 0 && (edge || (1 << n.level) * v.focal > v.coarse * Math.max(in.distance, 1f))) {
			Node[] finer = new Node[4];
			boolean all = true;
			for (int i = 0; i < 4; i++) {
				int l = n.level - 1, x = n.x * 2 + (i & 1), z = n.z * 2 + (i >> 1);
				if (l == 0 && edge && v.cover.touches(0, x, z) && v.cover.state(x, z) == 2) {
					// the game draws it; it is made all the same if it may soon be needed
					if (v.cover.depth(x, z) < 6 && held < v.budget / 10 * 9) node(0, x, z, false, 1e5f);
					continue;
				}
				Node known = ALL.get(Store.key(l, x, z));
				float d = distance(l, x, z, known);
				if (d > v.far) continue;
				boolean seen = in.seen && seen(l, x, z, known);
				if (!seen && (!v.around || held > v.budget / 4 * 3)) continue;
				finer[i] = node(l, x, z, seen, d);
				all &= finer[i].ready() || !seen;
			}
			if (all) {
				for (Node f : finer) if (f != null) visit(f);
				return;
			}
		}
		if (in.seen && n.ready() && !n.empty() && DRAWN.size() < MOST) DRAWN.add(n);
	}

	/** Chooses {@link #DRAWN} and sees to it that what is missing gets made. */
	static void choose(Far.World w, Look v) {
		look = v;
		view = v.view;
		Scene scene = SCENES[view];
		WANTED = scene.wanted;
		DRAWN = scene.drawn;
		GOING = scene.going;
		BEFORE = scene.before;
		frame++;
		scene.last = scene.now;
		scene.now = frame;
		if (pictures != Swatch.generation()) {
			pictures = Swatch.generation();
			forget();
		}
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (plain != !cfg.farTextures) {
			plain = !cfg.farTextures;
			for (Node n : ALL.values()) if (n.level == 0) n.stale = true;
		}
		w.palette.plain = plain;
		news(w.store);
		take(Far.android() ? 2_000_000L : 4_000_000L);
		BEFORE.clear();
		BEFORE.addAll(DRAWN);
		BEFORE.addAll(GOING);
		DRAWN.clear();
		GOING.clear();
		WANTED.clear();
		int top = Store.LEVELS - 1, s = Field.N << top;
		for (int z = (int) Math.floor((v.z - v.far) / s); z <= (int) Math.floor((v.z + v.far) / s); z++) {
			for (int x = (int) Math.floor((v.x - v.far) / s); x <= (int) Math.floor((v.x + v.far) / s); x++) {
				Node known = ALL.get(Store.key(top, x, z));
				float d = distance(top, x, z, known);
				boolean seen = seen(top, x, z, known);
				if (d > v.far || !seen && !v.around) continue;
				visit(node(top, x, z, seen, d));
			}
		}
		DRAWN.sort((a, b) -> Float.compare(a.in().distance, b.in().distance));
		turn(v.smooth, scene.last);
		make(w);
		thin(v.budget);
	}

	/** One level of detail takes the place of another: for a moment both are drawn, each a part of the points. */
	private static void turn(boolean smooth, long last) {
		long now = System.currentTimeMillis();
		for (Node n : DRAWN) {
			Seat in = n.in();
			if (in.drawn != last) in.comes = smooth && replaces(n, last) ? now : 0;
			in.goes = 0;
		}
		for (Node n : DRAWN) n.in().drawn = frame;
		for (Node n : DRAWN) if (now - n.in().comes >= TURNING) n.in().comes = 0;
		if (!smooth) return;
		for (Node n : BEFORE) {
			Seat in = n.in();
			if (in.drawn == frame || n.solid == null && n.water == null) continue;
			if (in.goes == 0 && in.drawn == last && replaces(n, frame)) in.goes = now;
			if (in.goes != 0 && now - in.goes < TURNING && !GOING.contains(n)) {
				n.used = frame;
				GOING.add(n);
			}
		}
	}

	/** Whether a coarser or a finer one of the same place was part of that picture. */
	private static boolean replaces(Node n, long picture) {
		Node p = n.level < Store.LEVELS - 1 ? ALL.get(Store.key(n.level + 1, n.x >> 1, n.z >> 1)) : null;
		if (p != null && p.in().drawn == picture) return true;
		if (n.level == 0) return false;
		for (int i = 0; i < 4; i++) {
			Node c = ALL.get(Store.key(n.level - 1, n.x * 2 + (i & 1), n.z * 2 + (i >> 1)));
			if (c != null && c.in().drawn == picture) return true;
		}
		return false;
	}

	/** Above 0: the part of its points that is there already; below 0: the part that has gone; 0: whole. */
	static float fade(Node n) {
		Seat in = n.in();
		if (in.goes != 0) return -Math.max(0.01f, Math.min(1f, (System.currentTimeMillis() - in.goes) / (float) TURNING));
		return in.comes == 0 ? 0f : Math.max(0.01f, Math.min(1f, (System.currentTimeMillis() - in.comes) / (float) TURNING));
	}

	// ---------------------------------------------------------------- making

	private static void make(Far.World w) {
		int threads = Far.android() ? 1 : 2;
		if (makers == null) {
			makers = Executors.newFixedThreadPool(threads, r -> {
				Thread t = new Thread(r, "Nitrogenium far shapes");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY + 2);
				return t;
			});
		}
		// what can be seen first, what is missing before what has changed, coarse before fine, near before far
		WANTED.sort((a, b) -> a.in().seen != b.in().seen ? a.in().seen ? -1 : 1 : a.ready() != b.ready() ? a.ready() ? 1 : -1 : a.level != b.level ? b.level - a.level : Float.compare(a.in().distance, b.in().distance));
		long now = System.currentTimeMillis();
		for (Node n : WANTED) {
			if (MAKING.get() >= threads * 4) break;
			if (n.waiting || !n.stale || now < n.again) continue;
			n.waiting = true;
			n.stale = false;
			MAKING.incrementAndGet();
			int session = Nodes.session, cut = Nodes.cut, what = n.level == 0 ? look.things | n.made : 0;
			Store store = w.store;
			Palette palette = w.palette;
			makers.execute(() -> {
				Shell.Mesh m = null;
				try {
					Field f = store.get(n.level, n.x, n.z);
					if (n.level > 0 || palette.known(f)) {
						Field[] around = {store.get(n.level, n.x, n.z - 1), store.get(n.level, n.x, n.z + 1), store.get(n.level, n.x - 1, n.z), store.get(n.level, n.x + 1, n.z)};
						for (int i = 0; i < 4; i++) if (around[i].isEmpty()) around[i] = null;
						m = SHELL.get().make(f, around, n.level, n.level == 0 ? palette : null, w.floor, cut, what);
					}
				} catch (RuntimeException e) {
					Nitrogenium.LOGGER.warn("[Nitrogenium] A piece of the far world is missing", e);
				} finally {
					MAKING.decrementAndGet();
					MADE.add(new Made(n, m, session, what));
				}
			});
		}
	}

	private static void take(long nanos) {
		long end = System.nanoTime() + nanos;
		for (Made m; System.nanoTime() < end && (m = MADE.poll()) != null; ) {
			if (m.session != session) continue;
			Node n = m.node;
			n.waiting = false;
			if (m.mesh == null) { // the colours of some block are not known yet
				n.stale = true;
				n.again = System.currentTimeMillis() + 150;
				continue;
			}
			n.free();
			held -= n.bytes;
			n.solid = buffer(m.mesh.solid);
			n.water = buffer(m.mesh.water);
			n.thin = buffer(m.mesh.thin);
			n.solidCount = m.mesh.solid.length / Shell.INTS;
			n.waterCount = m.mesh.water.length / Shell.INTS;
			n.thinCount = m.mesh.thin.length / Shell.INTS;
			n.plantCount = m.mesh.plants;
			n.made = m.things;
			n.ends = m.mesh.ends;
			n.bytes = m.mesh.quads() * Shell.INTS * 4;
			n.low = m.mesh.low;
			n.high = m.mesh.high;
			n.heights = m.mesh.heights;
			held += n.bytes;
		}
	}

	private static GpuBuffer buffer(int[] data) {
		if (data.length == 0) return null;
		ByteBuffer b = MemoryUtil.memAlloc(data.length * 4);
		try {
			b.asIntBuffer().put(data);
			return RenderSystem.getDevice().createBuffer(() -> "nitrogenium far", GpuBuffer.USAGE_VERTEX, b);
		} finally {
			MemoryUtil.memFree(b);
		}
	}

	/** What has not been used for longest goes first. */
	static void thin(long most) {
		if (held <= most && ALL.size() < 6000) return;
		List<Node> old = new ArrayList<>();
		for (Node n : ALL.values()) if (n.used < frame && !n.waiting) old.add(n);
		old.sort((a, b) -> Long.compare(a.used, b.used));
		for (Node n : old) {
			if (held <= most / 8 * 7 && ALL.size() < 5000) break;
			n.free();
			held -= n.bytes;
			ALL.remove(Store.key(n.level, n.x, n.z));
		}
	}

	private static void news(Store store) {
		for (Long k; (k = store.changed.poll()) != null; ) {
			int l = Store.level(k), x = Store.x(k), z = Store.z(k);
			stale(l, x, z);
			// where it was empty until now its neighbours showed their sides
			stale(l, x - 1, z);
			stale(l, x + 1, z);
			stale(l, x, z - 1);
			stale(l, x, z + 1);
		}
	}

	private static void stale(int level, int x, int z) {
		Node n = ALL.get(Store.key(level, x, z));
		if (n != null) n.stale = true;
	}

	// ---------------------------------------------------------------- questions

	/** Which quads of a field's solid part can face the camera: pairs of first and end; how many numbers. */
	static int facing(Node n, double x, double y, double z, int[] to) {
		double s = Field.N << n.level;
		int count = 0;
		for (int i = 0, from = 0; i < 6; i++) {
			int end = n.ends[i];
			boolean any = end > from && switch (Shell.ORDER[i]) {
				case Shell.NORTH -> z < (n.z + 1) * s;
				case Shell.SOUTH -> z > n.z * s;
				case Shell.WEST -> x < (n.x + 1) * s;
				case Shell.EAST -> x > n.x * s;
				case Shell.UP -> y > n.low;
				default -> y < n.high;
			};
			if (any) {
				// a small part between two others costs less than one more call
				if (count > 0 && from - to[count - 1] < 400) to[count - 1] = end;
				else {
					to[count++] = from;
					to[count++] = end;
				}
			}
			from = end;
		}
		return count;
	}

	/** What a look shows within some blocks of a place, in all directions; of the two finest levels only. */
	static void around(Look v, double x, double z, float reach, List<Node> to) {
		if (v.cover == null) return;
		int s = Field.N * 2;
		for (int j = (int) Math.floor((z - reach) / s); j <= (int) Math.floor((z + reach) / s); j++) {
			for (int i = (int) Math.floor((x - reach) / s); i <= (int) Math.floor((x + reach) / s); i++) {
				double dx = beyond((double) i * s - x, s), dz = beyond((double) j * s - z, s), d = Math.sqrt(dx * dx + dz * dz);
				if (d > reach) continue;
				boolean fine = v.cover.touches(1, i, j) || 2 * v.focal > v.coarse * Math.max(d, 1);
				Node whole = fine ? null : ALL.get(Store.key(1, i, j));
				if (whole != null && whole.ready() && !whole.empty()) {
					to.add(whole);
					continue;
				}
				for (int k = 0; k < 4; k++) {
					int a = i * 2 + (k & 1), b = j * 2 + (k >> 1);
					Node n = ALL.get(Store.key(0, a, b));
					if (n != null && n.ready() && !n.empty() && v.cover.state(a, b) != 2) to.add(n);
				}
			}
		}
	}

	/** Height of the ground at a place as finely as it is known, {@code none} if it is not. */
	static int ground(double x, double z, int none) {
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
		for (int l = 0; l < Store.LEVELS; l++) {
			Node n = ALL.get(Store.key(l, bx >> l + Field.BITS, bz >> l + Field.BITS));
			if (n == null || !n.ready()) continue;
			short h = n.heights[(bz >> l & Field.N - 1) * Field.N + (bx >> l & Field.N - 1)];
			if (h != Short.MIN_VALUE) return h;
			if (l == 0) return none;
		}
		return none;
	}

	static long held() {
		return held;
	}

	static String state(int view) {
		int[] levels = new int[Store.LEVELS];
		List<Node> DRAWN = SCENES[view].drawn, WANTED = SCENES[view].wanted;
		long quads = 0, thin = 0;
		for (Node n : DRAWN) {
			levels[n.level]++;
			quads += n.solidCount + n.waterCount;
			thin += n.thinCount;
		}
		return DRAWN.size() + " drawn " + Arrays.toString(levels) + ", " + quads / 1000 + "k quads, " + thin / 1000 + "k thin, " + ALL.size() + " known, " + (held >> 20) + " MB, " + WANTED.size() + " wanted";
	}

	/** Everything that could be seen better is there. */
	static boolean settled(int view) {
		if (!MADE.isEmpty()) return false;
		for (Node n : SCENES[view].wanted) if (n.seats[view] != null && n.seats[view].seen && (!n.ready() || n.waiting && n.level == 0)) return false;
		return true;
	}
}
