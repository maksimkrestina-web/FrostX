package dev.nitrogenium.render.light;

import dev.nitrogenium.compat.VertexLayout;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.far.FarShadow;
import dev.nitrogenium.render.post.GlProgram;
import dev.nitrogenium.terrain.Terrain;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

/**
 * What the sun (or the moon) sees: up to three depth maps of growing size around the player, drawn with raw GL
 * straight from the engine's memory. The near map is fine and drawn every frame; the wide ones change little from frame
 * to frame and are kept while they still fit. Every map remembers the direction and the place it was drawn for, so a
 * kept one stays exact while the player walks. The caller saves and restores GL state.
 */
public final class SunShadows {
	public static final int MAPS = 3;
	/** How far a map may be from the camera before it is drawn again, as a share of its half width. */
	private static final double[] KEEP = {0.0, 0.03, 0.05};
	/** Frames a map is kept at most / at least while blocks around it change. */
	private static final int[] MOST = {1, 3, 12}, LEAST = {1, 2, 6};
	/** The light may turn by this much before a kept map is drawn again (cosine). */
	private static final float TURN = (float) Math.cos(Math.toRadians(0.12));

	private static final class Map {
		/** World position to clip space, relative to (x, y, z). */
		final Matrix4f clip = new Matrix4f();
		/** Relative to this frame's camera, to 0..1. */
		final Matrix4f now = new Matrix4f();
		final Vector3f light = new Vector3f();
		double x, y, z;
		float half, depth;
		boolean valid, due;
		int age, revision;
	}

	private static final Map[] MAP = {new Map(), new Map(), new Map()};
	private static int texture, fbo, size, used;
	private static int vao, entityVao, entityVbo, quadIndices, quadIndexCapacity;
	private static int world;
	private static int draws, drawCalls, entityQuads;
	private static final float[] M = new float[16];
	private static final Matrix4f SCALE = new Matrix4f();
	private static final Vector3f R = new Vector3f(), U = new Vector3f();
	private static FloatBuffer staging;

	private SunShadows() {
	}

	/** Whether the blocks of the world can be drawn from the light: only the mod's own engine can. */
	public static boolean possible() {
		return Terrain.active();
	}

	public static int texture() {
		return texture;
	}

	/** Maps that can be read this frame. */
	public static int maps() {
		return used;
	}

	/** Position relative to the camera to 0..1 in map {@code i}. */
	public static Matrix4f matrix(int i) {
		return MAP[i].now;
	}

	public static float half(int i) {
		return MAP[i].half;
	}

	public static float depth(int i) {
		return MAP[i].depth;
	}

	public static float texel(int i) {
		return 2f * MAP[i].half / size;
	}

	public static int drawCalls() {
		return drawCalls;
	}

	public static int entityQuads() {
		return entityQuads;
	}

	/** Forgets the maps' contents: they are drawn again (another world, shaders switched on). */
	public static void invalidate() {
		for (Map m : MAP) m.valid = false;
	}

	/** Frees the maps (tens of megabytes) while shadows are off. */
	public static void release() {
		used = 0;
		invalidate();
		if (texture == 0) return;
		GL11.glDeleteTextures(texture);
		texture = 0;
		size = 0;
	}

	/** One value per map: half its width in blocks. The last one reaches as far as the setting says. */
	private static float width(int i, int maps, float distance) {
		if (i == maps - 1) return distance;
		return i == 0 ? Math.min(14f, distance * 0.3f) : Math.min(52f, distance * 0.42f);
	}

	/**
	 * Decides which maps are drawn this frame and where they look, and updates the matrices of all.
	 * {@code axis}: the axis the sky turns around.
	 */
	public static void aim(int worldId, double cx, double cy, double cz, Vector3f light, Vector3f axis, int resolution, int maps, float distance) {
		for (Map m : MAP) m.due = false;
		if (!possible()) {
			used = 0;
			return;
		}
		if (texture == 0 || size != resolution) allocate(resolution);
		if (world != worldId) {
			world = worldId;
			invalidate();
		}
		used = maps;
		int revision = Terrain.engine().changes(cx, cz, distance + 48);
		for (int i = 0; i < maps; i++) {
			Map m = MAP[i];
			float half = width(i, maps, distance);
			double dx = cx - m.x, dy = cy - m.y, dz = cz - m.z, keep = half * KEEP[i];
			m.age++;
			m.due = !m.valid || m.half != half || m.age >= MOST[i] || dx * dx + dy * dy + dz * dz > keep * keep
					|| light.dot(m.light) < TURN || revision != m.revision && m.age >= LEAST[i];
			if (m.due) {
				aim(m, cx, cy, cz, light, axis, half);
				m.revision = revision;
				m.age = 0;
			}
			// the map holds positions relative to where it was drawn from
			m.now.set(SCALE.scaling(0.5f).setTranslation(0.5f, 0.5f, 0.5f)).mul(m.clip)
					.translate((float) (cx - m.x), (float) (cy - m.y), (float) (cz - m.z));
		}
	}

	/**
	 * Draws the maps {@link #aim} chose. The frame block must be up to date (the wind moves leaves the same way in both).
	 * {@code others} and {@code own}: quads of creatures, the first relative to a point (ox, oy, oz) away from the camera.
	 */
	public static void draw(GlProgram program, GlProgram blocks, GlProgram far, int atlas, float[] others, int otherVertices, float ox, float oy, float oz, float[] own, int ownVertices) {
		drawCalls = entityQuads = 0;
		for (int i = 0; i < used; i++) {
			Map m = MAP[i];
			if (!m.due) continue;
			draw(i, m, program, blocks, far, atlas, i < 2 ? others : null, otherVertices, ox, oy, oz, i < 2 ? own : null, ownVertices);
			m.valid = true;
		}
	}

	/** Light view around the camera; its centre moves in whole texels, so shadow edges do not crawl while walking. */
	private static void aim(Map m, double cx, double cy, double cz, Vector3f light, Vector3f axis, float half) {
		R.set(axis).cross(light).normalize();
		U.set(light).cross(R);
		m.x = cx;
		m.y = cy;
		m.z = cz;
		m.half = half;
		m.light.set(light);
		double texel = 2.0 * half / size;
		double a = R.x * cx + R.y * cy + R.z * cz, b = U.x * cx + U.y * cy + U.z * cz;
		float offA = (float) (a - Math.floor(a / texel) * texel), offB = (float) (b - Math.floor(b / texel) * texel);
		float range = half * 2f + 160f, s = 1f / half, d = -1f / range;
		m.depth = 2f * range;
		m.clip.set(
				R.x * s, U.x * s, light.x * d, 0f,
				R.y * s, U.y * s, light.y * d, 0f,
				R.z * s, U.z * s, light.z * d, 0f,
				offA * s, offB * s, 0f, 1f);
	}

	private static void allocate(int resolution) {
		if (texture == 0) texture = GL11.glGenTextures();
		if (fbo == 0) {
			fbo = GL30.glGenFramebuffers();
			vao = GL30.glGenVertexArrays();
			entityVao = GL30.glGenVertexArrays();
			entityVbo = GL15.glGenBuffers();
			quadIndices = GL15.glGenBuffers();
		}
		size = resolution;
		invalidate();
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, texture);
		GL12.glTexImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, GL14.GL_DEPTH_COMPONENT24, size, size, MAPS, 0, GL11.GL_DEPTH_COMPONENT,
				GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
		GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL30.glFramebufferTextureLayer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, texture, 0, 0);
		GL11.glDrawBuffer(GL11.GL_NONE);
		GL11.glReadBuffer(GL11.GL_NONE);
		int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
		if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
			throw new IllegalStateException("shadow maps not possible: 0x" + Integer.toHexString(status));
		}
	}

	private static void draw(int layer, Map m, GlProgram program, GlProgram blocks, GlProgram far, int atlas, float[] others, int otherVertices, float ox, float oy, float oz,
			float[] own, int ownVertices) {
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL30.glFramebufferTextureLayer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, texture, 0, layer);
		GL11.glViewport(0, 0, size, size);
		GL11.glEnable(GL11.GL_DEPTH_TEST);
		GL11.glDepthFunc(GL11.GL_LESS);
		GL11.glDepthMask(true);
		GL11.glClearDepth(1.0);
		GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
		GL11.glDisable(GL11.GL_CULL_FACE);
		GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
		GL11.glPolygonOffset(1.5f, 2f);
		GL20.glUseProgram(program.id);
		m.clip.get(M);
		program.set("LightMat", M);
		program.set("Atlas", 0);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
		GL30.glBindVertexArray(vao);
		draws = 0;
		blocks(layer, m, blocks, atlas);
		if (layer > 0 && far != null && FarShadow.wanted()) {
			draws += FarShadow.cast(far, atlas, M, m.x, m.y, m.z, m.half, m.light.x, m.light.y, m.light.z, SunShadows::bindQuadIndices);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
			GL30.glBindVertexArray(vao);
		}
		GL20.glUseProgram(program.id);
		if (others != null && otherVertices >= 4) entities(others, otherVertices, ox, oy, oz, program);
		if (own != null && ownVertices >= 4) entities(own, ownVertices, 0, 0, 0, program);
		drawCalls += draws;
	}

	private static void entities(float[] data, int vertices, float ox, float oy, float oz, GlProgram program) {
		int quads = vertices / 4, floats = quads * 12;
		if (staging == null || staging.capacity() < floats) {
			int n = Math.max(floats, 3 * 16_384);
			staging = staging == null ? MemoryUtil.memAllocFloat(n) : MemoryUtil.memRealloc(staging, n);
		}
		staging.clear();
		staging.put(data, 0, floats).flip();
		GL30.glBindVertexArray(entityVao);
		bindQuadIndices(quads);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, entityVbo);
		GL15.glBufferData(GL15.GL_ARRAY_BUFFER, staging, GL15.GL_STREAM_DRAW);
		GL20.glEnableVertexAttribArray(0);
		GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 12, 0L);
		program.set("Offset", ox, oy, oz);
		program.set("Holes", 0);
		GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, GL11.GL_UNSIGNED_INT, 0L);
		GL30.glBindVertexArray(vao);
		entityQuads += quads;
		draws++;
	}

	/** The sections of the world that lie in the map, with the sides that face the light. */
	private static void blocks(int layer, Map map, GlProgram program, int atlas) {
		Engine engine = Terrain.engine();
		if (engine == null) return;
		GL20.glUseProgram(program.id);
		program.set("LightMat", M);
		program.set("Atlas", 0);
		int x = (int) Math.floor(map.x), y = (int) Math.floor(map.y), z = (int) Math.floor(map.z);
		program.set("neCamera", x, y, z);
		program.set("neCameraPart", (float) (x - map.x), (float) (y - map.y), (float) (z - map.z));
		int[] solid = Terrain.SHADOWS;
		for (int i = 0; i < solid.length; i++) {
			boolean holes = i > 0;
			program.set("Holes", holes ? 1 : 0);
			program.set("Sway", holes ? 1 : 0);
			draws += engine.cast(layer * solid.length + i, solid[i], M, map.x, map.y, map.z, map.light.x, map.light.y, map.light.z);
		}
	}

	/** Index buffer 0 1 2 2 3 0, 4 5 6 6 7 4... for at least {@code quads} quads, bound to the current vertex array. */
	private static void bindQuadIndices(int quads) {
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, quadIndices);
		if (quads <= quadIndexCapacity) return;
		int n = Math.max(quads, Math.max(16_384, quadIndexCapacity * 2));
		IntBuffer b = MemoryUtil.memAllocInt(n * 6);
		try {
			for (int q = 0; q < n; q++) {
				int v = q * 4;
				b.put(v).put(v + 1).put(v + 2).put(v + 2).put(v + 3).put(v);
			}
			b.flip();
			GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, b, GL15.GL_STATIC_DRAW);
		} finally {
			MemoryUtil.memFree(b);
		}
		quadIndexCapacity = n;
	}
}
