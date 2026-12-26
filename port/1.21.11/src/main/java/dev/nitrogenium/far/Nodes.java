package dev.nitrogenium.far;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.film.Clock;
import dev.nitrogenium.gfx.Buf;
import dev.nitrogenium.mesh.Swatch;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The shapes of the remembered world on the GPU, and which of them make up a picture. The world is a tree: a field that would
 * look too coarse is replaced by its four finer ones as soon as all of them are there, so there is never a hole. Shared by the
 * 3D map and the far world. Render thread.
 * <p>
 * Which fields these are is decided for a place and a direction with something to spare, and holds while the camera moves a little;
 * a frame only leaves out what it does not see. A field that has changed is made anew when somebody sees the change, or when it has
 * been quiet for a while: during a flight new land changes with every chunk that comes, right where the game draws it itself.
 */
final class Nodes {
	static final int MOST = 1500;
	/** From this level on fields stay, also behind the camera and when memory is short: there is always something to show. */
	private static final int KEPT = 3;
	/** How long one level of detail turns into another, in milliseconds. */
	private static final long TURNING = 300;
	/** Pictures that are made side by side, each with a choice of its own. */
	static final int WORLD = 0, MAP = 1, SMALL = 2, VIEWS = 3;

	/** What a node is in one of the pictures: how far, whether it can be seen, whether a part of it is drawn by the game already. */
	static final class Seat {
		float distance;
		boolean seen, partly;
		/** Choice it was last part of; since when it appears or goes, 0 if it does not. */
		long drawn;
		long comes, goes;
	}

	static final class Node {
		final int level, x, z;
		Buf solid, water, thin, model;
		int solidCount, waterCount, thinCount, modelCount, bytes;
		/** Quads of {@link #thin} and of {@link #model} that are plants, they come first; what it was made with ({@link Shell#PLANTS}...). */
		int plantCount, modelPlants, made;
		int[] ends;
		int low, high;
		/** Null until it is there for the first time. */
		short[] heights;
		boolean stale = true, waiting;
		/** When something in it changed last, and first since it was made; at level 0 which of its 16 chunks. */
		long changed, since;
		int mask;
		long used, again;
		private Node[] kids;
		private final Node parent;
		private final Seat[] seats = new Seat[VIEWS];

		Node(int level, int x, int z, Node parent) {
			this.level = level;
			this.x = x;
			this.z = z;
			this.parent = parent;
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
			return solidCount + waterCount + thinCount + modelCount == 0;
		}

		void free() {
			for (Buf b : new Buf[]{solid, water, thin, model}) if (b != null) b.close();
			solid = water = thin = model = null;
			solidCount = waterCount = thinCount = modelCount = plantCount = modelPlants = 0;
		}
	}

	/** What a picture is made for. */
	static final class Look {
		/** {@link #WORLD}, {@link #MAP} or {@link #SMALL}. */
		final int view;
		double x, y, z;
		/** Turns places around the camera into clip space; the same as planes. */
		final Matrix4f matrix = new Matrix4f();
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
		/** Plants and fences it shows, and up to which distance; up to where everything looks as the game draws it. */
		int things;
		float thin, fine;

		Look(int view) {
			this.view = view;
		}

		void aim(Matrix4f m) {
			matrix.set(m);
			cone.set(m);
		}
	}

	private record Made(Node node, Shell.Mesh mesh, int session, int things) {
	}

	/** The lists of one picture, and what they were made for. */
	private static final class Scene {
		final List<Node> wanted = new ArrayList<>(), chosen = new ArrayList<>(), going = new ArrayList<>(), before = new ArrayList<>();
		/** Of these what this frame sees. */
		final List<Node> drawn = new ArrayList<>(), leaving = new ArrayList<>();
		/** Numbers of the last two choices. */
		long now, last;
		/** Something has changed: the next frame chooses again. */
		boolean dirty = true;
		long time;
		/** Fields in view that had nothing to show in the last choice, not even something coarse. */
		int bare;
		private double x, y, z;
		private float far, coarse, focal, fine, thin;
		private int things, cover;
		private final float[] turn = new float[6];
		/** What is seen from there, with some room to turn. */
		final FrustumIntersection wide = new FrustumIntersection();
		private final Matrix4f m = new Matrix4f();

		/** Whether the choice no longer fits what is asked for. */
		boolean outdated(Look v, long time) {
			if (dirty || time - this.time > 200) return true;
			double dx = v.x - x, dy = v.y - y, dz = v.z - z;
			if (dx * dx + dy * dy + dz * dz > (v.view == SMALL ? 1 : 9)) return true;
			if (v.far != far || v.coarse != coarse || v.things != things || v.fine != fine || v.thin != thin || Math.abs(v.focal / focal - 1) > 0.03f) return true;
			if (v.cover != null && (v.cover.lost() || v.cover.revision() != cover && time - this.time > 60)) return true;
			// turned by more than about four degrees
			float a = v.matrix.m03() * turn[0] + v.matrix.m13() * turn[1] + v.matrix.m23() * turn[2];
			return a < 0.9976f;
		}

		void takes(Look v, long time) {
			dirty = false;
			this.time = time;
			x = v.x;
			y = v.y;
			z = v.z;
			far = v.far;
			coarse = v.coarse;
			focal = v.focal;
			fine = v.fine;
			thin = v.thin;
			things = v.things;
			cover = v.cover == null ? 0 : v.cover.revision();
			if (v.cover != null) v.cover.seen();
			float l = (float) Math.sqrt(v.matrix.m03() * v.matrix.m03() + v.matrix.m13() * v.matrix.m13() + v.matrix.m23() * v.matrix.m23());
			turn[0] = v.matrix.m03() / l;
			turn[1] = v.matrix.m13() / l;
			turn[2] = v.matrix.m23() / l;
			wide.set(m.scaling(0.8f, 0.8f, 1f).mul(v.matrix));
		}
	}

	private static final Scene[] SCENES = {new Scene(), new Scene(), new Scene()};
	private static int view;

	private static final Long2ObjectOpenHashMap<Node> ALL = new Long2ObjectOpenHashMap<>();
	private static final ConcurrentLinkedQueue<Made> MADE = new ConcurrentLinkedQueue<>();
	private static final AtomicInteger MAKING = new AtomicInteger();
	/** The picture, near before far; what it has just replaced. */
	static List<Node> DRAWN = SCENES[0].drawn, GOING = SCENES[0].leaving;
	private static final ThreadLocal<Shell> SHELL = ThreadLocal.withInitial(Shell::new);
	private static ExecutorService makers;
	private static int session, pictures, cut = 9999;
	private static boolean plain, between;
	private static long frame = 1, held, made;
	private static Look look;
	private static Scene scene;

	private Nodes() {
	}

	/** Another world, other textures. */
	static void forget() {
		session++;
		for (Node n : ALL.values()) n.free();
		ALL.clear();
		for (Scene s : SCENES) {
			s.drawn.clear();
			s.leaving.clear();
			s.chosen.clear();
			s.going.clear();
			s.before.clear();
			s.wanted.clear();
			s.dirty = true;
		}
		held = 0;
		ease = 1f;
	}

	/** Under a roof of bedrock: what is above that height is taken off. */
	static void cut(int y) {
		if (cut == y) return;
		cut = y;
		for (Node n : ALL.values()) {
			n.stale = true;
			n.changed = 0;
		}
		for (Scene s : SCENES) s.dirty = true;
	}

	private static Node node(int level, int x, int z, Node parent, boolean seen, float distance) {
		int k = parent == null ? 0 : (z & 1) << 1 | x & 1;
		Node n = parent == null ? ALL.get(Store.key(level, x, z)) : parent.kids == null ? null : parent.kids[k];
		if (n == null) {
			ALL.put(Store.key(level, x, z), n = new Node(level, x, z, parent));
			if (parent != null) {
				if (parent.kids == null) parent.kids = new Node[4];
				parent.kids[k] = n;
			}
		}
		n.used = frame;
		Seat in = n.in();
		in.seen = seen;
		in.distance = distance;
		if (!n.waiting && (n.stale || lacks(n, distance) != 0)) scene.wanted.add(n);
		return n;
	}

	/** What a field of the finest level should have from here and does not. */
	private static int lacks(Node n, float distance) {
		if (n.level > 0) return 0;
		int want = distance < look.thin ? look.things : 0;
		if (distance < look.fine) want |= Shell.FINE | Shell.SHAPES;
		return want & ~n.made;
	}

	/** Whether a field that has changed is made anew now. What nobody sees waits until nothing changes there any more. */
	private static boolean due(Node n, long now) {
		if (!n.ready() || lacks(n, n.in().distance) != 0) return true;
		long quiet = now - n.changed, since = now - n.since;
		if (n.level > 0) return n.in().drawn == scene.now ? quiet > 400 || since > 2500 : quiet > 8000;
		Cover c = look.cover;
		if (c == null) return quiet > 700 || since > 3000;
		if (!c.touches(0, n.x, n.z)) return quiet > 400 || since > 3000;
		// the game draws what is new here, or will in a moment
		return quiet > 2500 && (quiet > 6000 || c.shows(n.x, n.z, n.mask));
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

	private static boolean seen(FrustumIntersection cone, int level, int x, int z, Node n) {
		Look v = look;
		double s = Field.N << level, x0 = x * s - v.x, z0 = z * s - v.z;
		boolean known = n != null && n.ready() && !n.empty();
		return cone.testAab((float) x0, (float) ((known ? n.low : -64) - v.y), (float) z0, (float) (x0 + s), (float) ((known ? n.high + 1 : 320) - v.y), (float) (z0 + s));
	}

	private static final Node[][] FINER = new Node[Store.LEVELS][4];

	private static void visit(Node n) {
		Look v = look;
		boolean edge = v.cover != null && v.cover.touches(n.level, n.x, n.z);
		Seat in = n.in();
		in.partly = edge;
		// what is shown finer already stays so for a while: a step back or a wider look changes nothing
		if (n.level > 0 && (edge || (1 << n.level) * v.focal > v.coarse * (finer(n) ? 0.85f : 1f) * Math.max(in.distance, 1f))) {
			Node[] finer = FINER[n.level];
			boolean all = true;
			for (int i = 0; i < 4; i++) {
				finer[i] = null;
				int l = n.level - 1, x = n.x * 2 + (i & 1), z = n.z * 2 + (i >> 1);
				if (l == 0 && edge && v.cover.touches(0, x, z) && v.cover.state(x, z) == 2) {
					// the game draws it; it is made all the same if it may soon be needed
					if (v.cover.depth(x, z) < 6 && held < v.budget / 10 * 9) node(0, x, z, n, false, 1e5f);
					continue;
				}
				Node known = n.kids == null ? null : n.kids[i];
				float d = distance(l, x, z, known);
				if (d > v.far) continue;
				boolean seen = in.seen && seen(scene.wide, l, x, z, known);
				// memory is short: behind the camera nothing new is made, but what is there stays
				if (!seen && (!v.around || l < KEPT && held > v.budget / 4 * 3 && (known == null || !known.ready()))) continue;
				finer[i] = node(l, x, z, n, seen, d);
				all &= finer[i].ready() || !seen;
			}
			if (all) {
				for (int i = 0; i < 4; i++) if (finer[i] != null) visit(finer[i]);
				return;
			}
		}
		if (in.seen && !n.ready()) scene.bare++;
		if (in.seen && n.ready() && !n.empty()) scene.chosen.add(n);
	}

	private static boolean finer(Node n) {
		if (n.kids == null) return false;
		for (Node c : n.kids) if (c != null && c.in().drawn == scene.last && scene.last != 0) return true;
		return false;
	}

	/** Chooses {@link #DRAWN} and sees to it that what is missing gets made. */
	static void choose(Far.World w, Look v) {
		look = v;
		view = v.view;
		scene = SCENES[view];
		DRAWN = scene.drawn;
		GOING = scene.leaving;
		if (pictures != Swatch.generation()) {
			pictures = Swatch.generation();
			forget();
		}
		long now = System.currentTimeMillis();
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (plain != !cfg.farTextures || between == cfg.leavesCulling) {
			plain = !cfg.farTextures;
			between = !cfg.leavesCulling;
			for (Node n : ALL.values()) {
				if (n.level != 0) continue;
				n.stale = true;
				n.changed = 0;
			}
			for (Scene s : SCENES) s.dirty = true;
		}
		w.palette.plain = plain;
		w.palette.between = between;
		news(w.store, now);
		if (take(Far.android() ? 1_500_000L : 4_000_000L)) for (Scene s : SCENES) s.dirty = true;
		if (scene.outdated(v, now)) select(w, v, now);
		// what this frame sees of it
		long shown = Clock.millis();
		scene.drawn.clear();
		scene.leaving.clear();
		for (Node n : scene.chosen) {
			if (scene.drawn.size() >= MOST) break;
			Seat in = n.in();
			if (in.comes != 0 && shown - in.comes >= TURNING) in.comes = 0;
			if (!n.empty() && seen(v.cone, n.level, n.x, n.z, n)) scene.drawn.add(n);
		}
		for (Node n : scene.going) {
			if (shown - n.in().goes < TURNING && !n.empty() && seen(v.cone, n.level, n.x, n.z, n)) scene.leaving.add(n);
		}
	}

	private static void select(Far.World w, Look v, long now) {
		frame++;
		scene.last = scene.now;
		scene.now = frame;
		scene.takes(v, now);
		scene.before.clear();
		scene.before.addAll(scene.chosen);
		scene.before.addAll(scene.going);
		scene.chosen.clear();
		scene.going.clear();
		scene.wanted.clear();
		scene.bare = 0;
		int top = Store.LEVELS - 1, s = Field.N << top;
		for (int z = (int) Math.floor((v.z - v.far) / s); z <= (int) Math.floor((v.z + v.far) / s); z++) {
			for (int x = (int) Math.floor((v.x - v.far) / s); x <= (int) Math.floor((v.x + v.far) / s); x++) {
				Node known = ALL.get(Store.key(top, x, z));
				float d = distance(top, x, z, known);
				boolean seen = seen(scene.wide, top, x, z, known);
				if (d > v.far || !seen && !v.around) continue;
				visit(node(top, x, z, null, seen, d));
			}
		}
		scene.chosen.sort((a, b) -> Float.compare(a.in().distance, b.in().distance));
		turn(v.smooth, scene.last, Clock.millis());
		make(w, now);
		thin(v.budget);
		if (v.view == WORLD) ease(v.budget, now);
	}

	/** Above 1: what can be seen does not fit into the memory, so everything is a little coarser. */
	private static float ease = 1f;
	private static long eased;

	static float ease() {
		return ease;
	}

	private static void ease(long most, long now) {
		if (held > most && now - eased > 1200 && ease < 5f) ease *= 1.25f;
		else if (held < most / 2 && now - eased > (held < most / 3 ? 2000 : 6000) && ease > 1f) ease = Math.max(1f, ease / 1.15f);
		else return;
		eased = now;
	}

	/** One level of detail takes the place of another: for a moment both are drawn, each a part of the points. */
	private static void turn(boolean smooth, long last, long now) {
		for (Node n : scene.chosen) {
			Seat in = n.in();
			if (in.drawn != last) in.comes = smooth && replaces(n, last) ? now : 0;
			in.goes = 0;
		}
		for (Node n : scene.chosen) n.in().drawn = frame;
		if (!smooth) return;
		for (Node n : scene.before) {
			Seat in = n.in();
			if (in.drawn == frame || n.solid == null && n.water == null) continue;
			if (in.goes == 0 && in.drawn == last && replaces(n, frame)) in.goes = now;
			if (in.goes != 0 && now - in.goes < TURNING && !scene.going.contains(n)) {
				n.used = frame;
				scene.going.add(n);
			}
		}
	}

	/** Whether a coarser or a finer one of the same place was part of that choice. */
	private static boolean replaces(Node n, long choice) {
		Node p = n.parent;
		if (p != null && p.in().drawn == choice) return true;
		if (n.kids == null) return false;
		for (Node c : n.kids) if (c != null && c.in().drawn == choice) return true;
		return false;
	}

	/** Above 0: the part of its points that is there already; below 0: the part that has gone; 0: whole. */
	static float fade(Node n) {
		Seat in = n.in();
		if (in.goes != 0) return -Math.max(0.01f, Math.min(1f, (Clock.millis() - in.goes) / (float) TURNING));
		return in.comes == 0 ? 0f : Math.max(0.01f, Math.min(1f, (Clock.millis() - in.comes) / (float) TURNING));
	}

	// ---------------------------------------------------------------- making

	private static void make(Far.World w, long now) {
		int threads = Far.android() ? 1 : 2;
		if (makers == null) {
			makers = Executors.newFixedThreadPool(threads, r -> {
				Thread t = new Thread(r, "Nitrogenium far shapes");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY + 2);
				return t;
			});
		}
		List<Node> wanted = scene.wanted;
		wanted.removeIf(n -> !due(n, now));
		if (MAKING.get() >= threads * 4 || wanted.isEmpty()) return;
		// what can be seen first, what is missing before what has changed, coarse before fine, near before far
		wanted.sort((a, b) -> a.in().seen != b.in().seen ? a.in().seen ? -1 : 1 : a.ready() != b.ready() ? a.ready() ? 1 : -1 : a.level != b.level ? b.level - a.level : Float.compare(a.in().distance, b.in().distance));
		for (Node n : wanted) {
			if (MAKING.get() >= threads * 4) break;
			if (n.waiting || now < n.again) continue;
			n.waiting = true;
			n.stale = false;
			n.mask = 0;
			n.since = 0;
			MAKING.incrementAndGet();
			float d = n.in().distance;
			int session = Nodes.session, cut = Nodes.cut, what = 0;
			if (n.level == 0) {
				boolean fine = d < look.fine * 1.1f || (n.made & Shell.FINE) != 0 && (d < look.fine * 1.7f || look.view != WORLD);
				what = look.things | n.made & (Shell.PLANTS | Shell.SHAPES) | (fine ? Shell.FINE | Shell.SHAPES : 0);
			}
			int things = what;
			Store store = w.store;
			Palette palette = w.palette;
			makers.execute(() -> {
				Shell.Mesh m = null;
				try {
					Field f = store.get(n.level, n.x, n.z);
					if (n.level > 0 || palette.known(f)) {
						Field[] around = new Field[(things & Shell.FINE) != 0 ? 8 : 4];
						for (int i = 0; i < around.length; i++) {
							int dx = i < 4 ? i == 2 ? -1 : i == 3 ? 1 : 0 : (i & 1) * 2 - 1, dz = i < 4 ? i == 0 ? -1 : i == 1 ? 1 : 0 : (i >> 1 & 1) * 2 - 1;
							around[i] = store.get(n.level, n.x + dx, n.z + dz);
							if (around[i].isEmpty()) around[i] = null;
						}
						m = SHELL.get().make(f, around, n.level, n.level == 0 ? palette : null, w.floor, cut, things, n.x, n.z);
					}
				} catch (RuntimeException e) {
					Nitrogenium.LOGGER.warn("[Nitrogenium] A piece of the far world is missing", e);
				} finally {
					MAKING.decrementAndGet();
					MADE.add(new Made(n, m, session, things));
				}
			});
		}
	}

	/** Brings finished shapes to the GPU, for about that long. Whether there were any. */
	private static boolean take(long nanos) {
		if (MADE.isEmpty()) return false;
		long end = System.nanoTime() + nanos;
		boolean any = false;
		for (Made m; System.nanoTime() < end && (m = MADE.poll()) != null; ) {
			if (m.session != session) continue;
			any = true;
			Node n = m.node;
			n.waiting = false;
			if (m.mesh == null) { // the colours of some block are not known yet
				n.stale = true;
				n.changed = 0;
				n.again = System.currentTimeMillis() + 150;
				continue;
			}
			made++;
			n.free();
			held -= n.bytes;
			n.solid = buffer(m.mesh.solid);
			n.water = buffer(m.mesh.water);
			n.thin = buffer(m.mesh.thin);
			n.model = buffer(m.mesh.model);
			n.solidCount = m.mesh.solid.length / Shell.INTS;
			n.waterCount = m.mesh.water.length / Shell.INTS;
			n.thinCount = m.mesh.thin.length / Shell.INTS;
			n.modelCount = m.mesh.model.length / Shell.MODEL_INTS;
			n.plantCount = m.mesh.plants;
			n.modelPlants = m.mesh.modelPlants;
			n.made = m.things;
			n.ends = m.mesh.ends;
			n.bytes = m.mesh.bytes();
			n.low = m.mesh.low;
			n.high = m.mesh.high;
			n.heights = m.mesh.heights;
			held += n.bytes;
		}
		return any;
	}

	private static Buf buffer(int[] data) {
		if (data.length == 0) return null;
		ByteBuffer b = MemoryUtil.memAlloc(data.length * 4);
		try {
			b.asIntBuffer().put(data);
			return Buf.shapes("far", b);
		} finally {
			MemoryUtil.memFree(b);
		}
	}

	/** What has not been used for longest goes first. */
	static void thin(long most) {
		if (held <= most && ALL.size() < 6000) return;
		// what another picture showed a moment ago is in use too
		long since = frame, now = System.currentTimeMillis();
		for (Scene s : SCENES) if (s.now != 0 && now - s.time < 1000) since = Math.min(since, s.now);
		List<Node> old = new ArrayList<>();
		for (Node n : ALL.values()) if (n.used < since && !n.waiting && n.kids == null) old.add(n);
		old.sort((a, b) -> Long.compare(a.used, b.used));
		for (Node n : old) {
			if (held <= most / 8 * 7 && ALL.size() < 5000) break;
			n.free();
			held -= n.bytes;
			ALL.remove(Store.key(n.level, n.x, n.z));
			Node p = n.parent;
			if (p == null) continue;
			boolean any = false;
			for (int i = 0; i < 4; i++) {
				if (p.kids[i] == n) p.kids[i] = null;
				any |= p.kids[i] != null;
			}
			if (!any) p.kids = null;
		}
	}

	private static void news(Store store, long now) {
		for (Store.News k; (k = store.changed.poll()) != null; ) {
			int l = Store.level(k.key()), x = Store.x(k.key()), z = Store.z(k.key()), m = k.mask();
			stale(l, x, z, m & 0xffff, now);
			// where it was empty until now its neighbours showed their sides
			boolean fresh = (m & Store.FRESH) != 0;
			if (l > 0 && !fresh) continue;
			if (fresh || (m & 0x1111) != 0) stale(l, x - 1, z, (m & 0x1111) << 3, now);
			if (fresh || (m & 0x8888) != 0) stale(l, x + 1, z, (m & 0x8888) >> 3, now);
			if (fresh || (m & 0x000f) != 0) stale(l, x, z - 1, (m & 0x000f) << 12, now);
			if (fresh || (m & 0xf000) != 0) stale(l, x, z + 1, (m & 0xf000) >> 12, now);
		}
	}

	private static void stale(int level, int x, int z, int mask, long now) {
		Node n = ALL.get(Store.key(level, x, z));
		if (n == null) return;
		if (!n.stale || n.since == 0) n.since = now;
		n.stale = true;
		n.changed = now;
		n.mask |= mask;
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

	/** Shapes made since the game was started (tests). */
	static long made() {
		return made;
	}

	static String state(int view) {
		int[] levels = new int[Store.LEVELS];
		Scene s = SCENES[view];
		long quads = 0, thin = 0, model = 0;
		int fine = 0;
		for (Node n : s.drawn) {
			levels[n.level]++;
			quads += n.solidCount + n.waterCount;
			thin += n.thinCount;
			model += n.modelCount;
			if ((n.made & Shell.FINE) != 0) fine++;
		}
		return s.drawn.size() + " drawn " + Arrays.toString(levels) + ", " + quads / 1000 + "k quads, " + thin / 1000 + "k thin, " + fine + " fine with " + model / 1000 + "k, " + ALL.size() + " known, "
				+ (held >> 20) + " MB, " + s.wanted.size() + " wanted, " + made + " made, " + s.bare + " bare, ease " + Math.round(ease * 100) + " %";
	}

	/** Everything that could be seen better is there. */
	static boolean settled(int view) {
		if (!MADE.isEmpty() || MAKING.get() > 0) return false;
		for (Node n : SCENES[view].wanted) if (n.seats[view] != null && n.seats[view].seen) return false;
		for (Node n : SCENES[view].chosen) if (n.stale || n.waiting) return false;
		return true;
	}
}
