package dev.nitrogenium.render.post;

import java.util.Arrays;

/**
 * Collects entity and block-entity geometry (camera-relative quads) while the world is drawn, so
 * the shadow pass can draw it from the sun. Render thread only.
 */
public final class EntityCapture {
	private static final int MAX_FLOATS = 3 * 240_000;
	private static float[] data = new float[3 * 16_384];
	private static int size;
	/**
	 * Render thread only. Not volatile: worker threads that read a stale value are rejected by the
	 * thread check in {@link #capturing()}, and a volatile read on every vertex of every buffer cost more.
	 */
	private static boolean active;
	private static Thread renderThread;
	private static int lastVertices;

	private EntityCapture() {
	}

	public static void begin() {
		renderThread = Thread.currentThread();
		size = 0;
		active = PostProcessor.active() && PostProcessor.settings().shadows && PostProcessor.settings().entityShadows;
	}

	public static void end() {
		active = false;
		lastVertices = size / 3;
	}

	/** Cheap check used per vertex. */
	public static boolean capturing() {
		return active && Thread.currentThread() == renderThread;
	}

	public static void add(float x, float y, float z) {
		if (size + 3 > data.length) {
			if (data.length >= MAX_FLOATS) return;
			data = Arrays.copyOf(data, Math.min(MAX_FLOATS, data.length * 2));
		}
		data[size++] = x;
		data[size++] = y;
		data[size++] = z;
	}

	/** Bounds of the last capture, for diagnostics. */
	public static String bounds() {
		int n = lastVertices * 3;
		if (n == 0) return "empty";
		float[] mn = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, mx = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
		for (int i = 0; i < n; i++) {
			int k = i % 3;
			mn[k] = Math.min(mn[k], data[i]);
			mx[k] = Math.max(mx[k], data[i]);
		}
		return String.format(java.util.Locale.ROOT, "x %.1f..%.1f y %.1f..%.1f z %.1f..%.1f", mn[0], mx[0], mn[1], mx[1], mn[2], mx[2]);
	}

	public static float[] data() {
		return data;
	}

	/** Whole quads captured in the last frame (vertices / 4 * 4). */
	public static int vertexCount() {
		return (lastVertices / 4) * 4;
	}
}
