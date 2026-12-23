package dev.nitrogenium.governor;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * Where the time of a frame goes, down to single steps of the game.
 * <p>
 * Minecraft marks the steps of a frame for its own profiler ("scheduledExecutables", "entities",
 * "sky", "hand", ...) in every version. {@link SectionFiller} listens to those marks; the mod adds its
 * own around things the game does not mark (creating buffers, textures and shaders, waiting for the
 * GPU, the mod's own work). Together they form a tree, and every step is charged with the time spent
 * in it but not in its children, so the parts add up to the whole frame.
 * <p>
 * One mark costs one clock read and a few memory writes, about a hundred marks per frame. Steps
 * with computed names (one per entity) are only counted, not timed and never looked up by name. No
 * objects are created once a step has been seen. Render thread only: calls from others are ignored.
 */
public final class FrameSections {
	/** What a step belongs to. The parts of one frame add up to the frame. */
	public enum Part {
		/** Between the steps, or in a step without a better name. */
		FRAME,
		/** World rendering that is none of the parts below. */
		WORLD, CHUNKS, ENTITIES, BLOCK_ENTITIES,
		/** Drawing the collected models: entities, chests and items together (the game does not separate them). */
		MODELS, PARTICLES, SKY, LIGHT, HAND, HUD, SCREEN, TICK, PACKETS, TASKS, TEXTURES, SHADERS, BUFFERS,
		/** Buffer swap, frame limiter and waiting for the GPU. */
		GPU, SOUND,
		/** Nitrogenium's own work. */
		MOD;

		public String key() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** Marks the mod sets itself; they keep their part wherever they appear. */
	public static final String BUFFER = "gl:buffer", TEXTURE = "gl:texture", SHADER = "gl:shader", WAIT = "gl:wait";
	private static final String OWN = "nitrogenium:";
	private static final Part[] PARTS = Part.values();

	/** The game's names, all versions. Only looked at where the parent is not already a part of its own. */
	private static final Map<String, Part> NAMES = new java.util.HashMap<>();

	private static void names(Part part, String... names) {
		for (String n : names) NAMES.put(n, part);
	}

	static {
		names(Part.WORLD, "world", "level");
		names(Part.CHUNKS, "terrain", "terrain_setup", "compile_sections", "cullTerrain", "compileSections", "translucent", "string",
				"prepareChunkDraws", "solidTerrain", "translucentTerrain", "uploadTerrainBuffers", "updateSectionOcclusion", "repositionCamera",
				"culling", "captureFrustum", "prepareCullFrustum", "translucent_sort", "Upload Global Buffers", "Upload Section Layer",
				"Upload Section Indices", "Compile Section");
		names(Part.ENTITIES, "entities", "submitEntities", "cullEntities");
		names(Part.BLOCK_ENTITIES, "blockentities", "blockEntities", "submitBlockEntities");
		names(Part.MODELS, "renderFeatures", "submitFeatures", "prepareFeatures", "renderSolidFeatures", "renderTranslucentFeatures");
		names(Part.PARTICLES, "particles");
		names(Part.SKY, "sky", "clouds", "cloud", "weather", "fog", "border");
		names(Part.LIGHT, "light_update_queue", "light_updates", "populateLightUpdates", "runLightUpdates", "lightTex", "lightmap");
		names(Part.HAND, "hand", "screenEffects", "screen effects");
		names(Part.HUD, "gui", "hud", "guiExtraction", "guiRendering", "toasts", "fpsPie");
		names(Part.SCREEN, "screen", "overlay");
		names(Part.TICK, "tick", "clientTick", "forcedTick");
		names(Part.PACKETS, "scheduledPacketProcessing");
		names(Part.TASKS, "scheduledExecutables");
		names(Part.TEXTURES, "textures");
		names(Part.GPU, "blit", "updateDisplay", "yield", "gpuAsync", "present", "swapBuffers", "frameLimiter", "swapchainBlit", "submit", "endFrame");
		names(Part.SOUND, "sound");
	}

	/** The part a step belongs to: by its own name, or that of the step around it. */
	static Part part(String name, Part parent) {
		if (name.startsWith("gl:")) {
			return switch (name) {
				case BUFFER -> Part.BUFFERS;
				case TEXTURE -> Part.TEXTURES;
				case SHADER -> Part.SHADERS;
				default -> Part.GPU;
			};
		}
		if (name.startsWith(OWN)) return Part.MOD;
		Part named = NAMES.get(name);
		if (named == null) return parent;
		if (parent == Part.FRAME || parent == Part.WORLD) return named;
		// inside a part only these are something else: "particles" of the tick is still the tick
		if (parent == Part.TICK && named == Part.TEXTURES || parent == Part.HUD && named == Part.SCREEN) return named;
		return parent;
	}

	private static final class Node {
		final String name;
		final Node parent;
		final Part part;
		Node[] children = new Node[4];
		int count;
		/** Time in this step without its children: the frame being measured, and the finished one. */
		long self, last;

		Node(String name, Node parent, Part part) {
			this.name = name;
			this.parent = parent;
			this.part = part;
		}

		Node child(String wanted) {
			// names are constants of the game: nearly always the same object
			for (int i = 0; i < count; i++) if (children[i].name == wanted) return children[i];
			for (int i = 0; i < count; i++) if (children[i].name.equals(wanted)) return children[i];
			if (nodeCount == NODES.length) return null;
			Node c = new Node(wanted, this, FrameSections.part(wanted, part));
			if (count == children.length) children = Arrays.copyOf(children, count * 2);
			children[count++] = c;
			NODES[nodeCount++] = c;
			return c;
		}
	}

	private static final int MAX_DEPTH = 64;
	/** Every step ever seen; when full, new ones are charged to the step around them. */
	private static final Node[] NODES = new Node[1024];
	private static int nodeCount;
	private static final Node ROOT = new Node("frame", null, Part.FRAME);

	static {
		NODES[nodeCount++] = ROOT;
	}

	private static Thread thread;
	private static Node current = ROOT;
	private static int depth;
	/** Steps entered since {@link #current} that are only counted, and that number for the steps around it. */
	private static int skipped;
	private static final int[] OUTER_SKIPPED = new int[MAX_DEPTH];
	private static long mark;
	private static int marks, lastMarks;
	private static final float[] LAST = new float[PARTS.length];

	private FrameSections() {
	}

	private static boolean elsewhere() {
		return Thread.currentThread() != thread;
	}

	private static void charge() {
		long now = System.nanoTime();
		current.self += now - mark;
		mark = now;
		marks++;
	}

	/** A step the mod marks itself; {@link #leave()} must follow, also after an exception where possible. */
	public static void enter(String name) {
		if (elsewhere()) return;
		Node child = depth < MAX_DEPTH ? current.child(name) : null;
		if (child == null) {
			skipped++;
			return;
		}
		charge();
		OUTER_SKIPPED[depth++] = skipped;
		skipped = 0;
		current = child;
	}

	public static void leave() {
		if (elsewhere()) return;
		if (skipped > 0) {
			skipped--;
			return;
		}
		// one leave too many: the frame started in the middle of a step (loading a world draws frames of its own)
		if (depth == 0) return;
		charge();
		skipped = OUTER_SKIPPED[--depth];
		current = current.parent;
	}

	/** A step of the game: below a step without a fixed name nothing is timed. */
	static void push(String name) {
		if (elsewhere()) return;
		if (skipped > 0) skipped++;
		else enter(name);
	}

	/** A step whose name would have to be computed. */
	static void pushUnnamed() {
		if (!elsewhere()) skipped++;
	}

	/** The render thread starts a new frame; the finished one can be read until the next call. */
	static void frame(long now) {
		thread = Thread.currentThread();
		if (mark != 0L) current.self += now - mark;
		mark = now;
		current = ROOT;
		depth = 0;
		skipped = 0;
		lastMarks = marks;
		marks = 0;
		Arrays.fill(LAST, 0f);
		for (int i = 0; i < nodeCount; i++) {
			Node n = NODES[i];
			n.last = n.self;
			if (n.self == 0L) continue;
			LAST[n.part.ordinal()] += n.self / 1_000_000f;
			n.self = 0L;
		}
	}

	/** Time of a part in the last finished frame, ms. */
	public static float last(Part part) {
		return LAST[part.ordinal()];
	}

	/** Adds the parts of the last finished frame (ms, by {@link Part#ordinal()}) to {@code sum}. */
	public static void addLast(double[] sum) {
		for (int i = 0; i < LAST.length; i++) sum[i] += LAST[i];
	}

	public static float[] copyLast() {
		return LAST.clone();
	}

	/** Marks set during the last finished frame, for the cost of measuring. */
	public static int lastMarks() {
		return lastMarks;
	}

	/** "chunks 12.3, models 4.0": the largest parts first, those under {@code min} ms left out. */
	public static String describe(float[] parts, float min) {
		StringBuilder s = new StringBuilder();
		float[] left = parts.clone();
		for (int shown = 0; shown < 12; shown++) {
			int best = 0;
			for (int i = 1; i < left.length; i++) if (left[i] > left[best]) best = i;
			if (left[best] < min || left[best] <= 0f) break;
			if (!s.isEmpty()) s.append(", ");
			s.append(PARTS[best].key()).append(' ').append(ms(left[best]));
			left[best] = 0f;
		}
		return s.toString();
	}

	private static String ms(float v) {
		return v >= 10f ? String.valueOf(Math.round(v)) : String.valueOf(Math.round(v * 10f) / 10f);
	}

	/**
	 * The steps of the last finished frame that took longest by themselves, with the way to them:
	 * "render>world>level>terrain>gl:buffer 412, tick>level 31". Creates strings: for rare slow frames.
	 */
	public static String slowest(int count, float min) {
		StringBuilder s = new StringBuilder();
		boolean[] used = new boolean[nodeCount];
		for (int shown = 0; shown < count; shown++) {
			int best = -1;
			for (int i = 0; i < nodeCount; i++) if (!used[i] && (best < 0 || NODES[i].last > NODES[best].last)) best = i;
			if (best < 0 || NODES[best].last < min * 1_000_000f || NODES[best].last <= 0L) break;
			used[best] = true;
			if (!s.isEmpty()) s.append(", ");
			path(s, NODES[best], 0);
			s.append(' ').append(ms(NODES[best].last / 1_000_000f));
		}
		return s.toString();
	}

	/** The innermost five names are enough to find the place. */
	private static void path(StringBuilder s, Node n, int level) {
		if (n.parent != null && n.parent != ROOT && level < 4) {
			path(s, n.parent, level + 1);
			s.append('>');
		}
		s.append(n.name);
	}

	/** Nanoseconds one mark costs on this device: enter and leave a step many times. */
	public static double markNanos() {
		if (elsewhere() || skipped != 0 || depth == MAX_DEPTH) return 0;
		long start = System.nanoTime();
		for (int i = 0; i < 2000; i++) {
			enter("nitrogenium:bench");
			leave();
		}
		return (System.nanoTime() - start) / 4000.0;
	}
}
