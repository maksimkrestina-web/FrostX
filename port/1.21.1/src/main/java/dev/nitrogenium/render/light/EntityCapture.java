package dev.nitrogenium.render.light;

import dev.nitrogenium.render.vertex.Shape;
import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/**
 * Collects the geometry of creatures and block entities (quads, relative to the camera) while the world is drawn, so
 * that the shadow maps of the next frame can have them in it. The maps are drawn before the world, which reads them,
 * so a creature's shadow is one frame behind the creature. Render thread only.
 */
public final class EntityCapture {
	private static final int MAX_FLOATS = 3 * 240_000;

	/** Vertices of one group: x, y, z each. */
	static final class Group {
		float[] data = new float[3 * 4096];
		int size;

		void add(float x, float y, float z) {
			if (size + 3 > data.length) {
				if (data.length >= MAX_FLOATS) return;
				data = Arrays.copyOf(data, Math.min(MAX_FLOATS, data.length * 2));
			}
			data[size++] = x;
			data[size++] = y;
			data[size++] = z;
		}

		/** {@code n} vertices from a buffer, {@code down}: how far they are drawn above their place. */
		void add(long p, int n, float down) {
			if (size + n * 3 > data.length) {
				if (data.length >= MAX_FLOATS) return;
				data = Arrays.copyOf(data, Math.min(MAX_FLOATS, Math.max(size + n * 3, data.length * 2)));
				if (size + n * 3 > data.length) return;
			}
			for (int i = 0; i < n; i++, p += Shape.VERTEX) {
				data[size++] = MemoryUtil.memGetFloat(p);
				data[size++] = MemoryUtil.memGetFloat(p + 4) - down;
				data[size++] = MemoryUtil.memGetFloat(p + 8);
			}
		}

		/** Whole quads only. */
		int vertices() {
			return size / 12 * 4;
		}
	}

	/** Others stand still between two frames, the player's own body moves with the camera. */
	static final Group OTHERS = new Group(), OWN = new Group();
	/** Camera position the vertices are relative to. */
	static double camX, camY, camZ;

	/**
	 * Not volatile: worker threads that read a stale value are rejected by the thread check in
	 * {@link #capturing()}, and a volatile read on every vertex of every buffer cost more.
	 */
	private static boolean active;
	private static Thread renderThread;

	private EntityCapture() {
	}

	static boolean wanted() {
		LightSettings s = Lighting.settings();
		return Lighting.running() && s.shadows != LightSettings.Shadows.OFF && s.entityShadows;
	}

	/** After the solid blocks: what is drawn from here on is not terrain. */
	public static void begin() {
		renderThread = Thread.currentThread();
		OTHERS.size = OWN.size = 0;
		active = Lighting.drawing() && wanted();
		if (active) {
			var at = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
			camX = at.x;
			camY = at.y;
			camZ = at.z;
		}
	}

	public static void end() {
		active = false;
	}

	/** Cheap check used per vertex. */
	public static boolean capturing() {
		return active && Thread.currentThread() == renderThread;
	}

	public static void add(float x, float y, float z) {
		// the own player in first person is drawn far above the camera (see OwnShadow)
		if (y > OwnShadow.OFFSET * 0.5f) OWN.add(x, y - OwnShadow.OFFSET, z);
		else OTHERS.add(x, y, z);
	}

	/** Whole sides that were just written into a vertex buffer, laid out as {@link Shape#VERTEX} says. */
	public static void add(long p, int vertices) {
		if (MemoryUtil.memGetFloat(p + 4) > OwnShadow.OFFSET * 0.5f) OWN.add(p, vertices, OwnShadow.OFFSET);
		else OTHERS.add(p, vertices, 0f);
	}

	/** Vertices of the last frame (diagnostics). */
	public static int vertexCount() {
		return OTHERS.vertices() + OWN.vertices();
	}

	/** Extent of the last capture (diagnostics). */
	public static String bounds() {
		StringBuilder b = new StringBuilder();
		for (Group g : new Group[]{OTHERS, OWN}) {
			float[] lo = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, hi = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
			for (int i = 0; i < g.vertices() * 3; i++) {
				lo[i % 3] = Math.min(lo[i % 3], g.data[i]);
				hi[i % 3] = Math.max(hi[i % 3], g.data[i]);
			}
			b.append(g == OWN ? " own " : "others ").append(g.vertices() == 0 ? "empty" : String.format(java.util.Locale.ROOT,
					"x %.1f..%.1f y %.1f..%.1f z %.1f..%.1f", lo[0], hi[0], lo[1], hi[1], lo[2], hi[2]));
		}
		return b.toString();
	}
}
