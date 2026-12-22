package dev.nitrogenium.render.region;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.opengl.GlBuffer;
import dev.nitrogenium.Nitrogenium;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
/**
 * Sun shadow map drawn straight from vanilla's shared terrain buffers (solid and cutout layers) with raw GL:
 * an orthographic depth render from the sun around the camera. The post chain then reconstructs
 * each pixel's position from depth and compares it with this map (deferred shadows), so the
 * game's own shaders stay untouched. Caller saves and restores GL state.
 */
public final class ShadowRenderer {
	private static int program, vao, fbo, depthTex, size, sampler, entityVao, entityVbo, quadIndices, quadIndexCapacity;
	private static int locLight, locOffset, locAtlas, locAlpha, locDepth01;
	/** 1 when the game set clip space depth to 0..1 (26.2+ with ARB_clip_control); the map holds the same values either way. */
	private static int depth01;
	private static final ShadowSections SECTIONS = new ShadowSections();
	private static int terrainDraws;
	private static int stride, positionAt, uvAt;
	private static String failure;
	private static final Matrix4f lightMat = new Matrix4f();
	private static final float[] MATRIX = new float[16];
	// render-thread scratch for building the light matrix (no allocation per shadow frame)
	private static final Vector3f CENTER = new Vector3f(), DIR = new Vector3f(), UP = new Vector3f();
	private static final Matrix4f VIEW = new Matrix4f();
	private static final Vector4f C4 = new Vector4f();
	private static final Vector3f origin = new Vector3f();
	/**
	 * Light direction the map is drawn with. It follows the sun in steps of {@link #TURN_STEP_COS}
	 * (0.25 degrees, a bit more than one step per second of game time) instead of every frame: a map
	 * that turns a tiny bit every frame makes every shadow edge crawl, the texel grid snapping below
	 * only holds still while the direction does. Jumps ({@code /time set}, sleeping) apply at once.
	 */
	private static final Vector3f STABLE_DIR = new Vector3f(0, 1, 0);
	private static boolean stableDirSet;
	private static final float TURN_STEP_COS = (float) Math.cos(Math.toRadians(0.25));
	private static int originX, originY, originZ;
	private static boolean valid;
	private static int frameCounter;
	private static int lastDrawCalls;

	private ShadowRenderer() {
	}

	public static String failure() {
		return failure;
	}

	public static boolean valid() {
		return valid && failure == null;
	}

	public static int texture() {
		return depthTex;
	}

	private static int lastEntityQuads;

	public static int entityQuads() {
		return lastEntityQuads;
	}

	public static int drawCalls() {
		return lastDrawCalls;
	}

	/** World (block) coordinates of the origin the shadow matrix is relative to. */
	public static int originX() {
		return originX;
	}

	public static int originY() {
		return originY;
	}

	public static int originZ() {
		return originZ;
	}

	/** Maps a position relative to {@link #originX()}.. into light clip space. */
	public static Matrix4f matrix() {
		return lightMat;
	}

	public static void invalidate() {
		valid = false;
	}

	/**
	 * Frees the depth map (4 to 64 MB) while shadows are off; the next {@link #render} allocates it
	 * again. Program, VAOs and the small entity buffer stay: they cost next to nothing.
	 */
	public static void releaseMap() {
		if (depthTex == 0) return;
		try {
			GL11.glDeleteTextures(depthTex);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.debug("[Nitrogenium] shadow map release failed", t);
		}
		depthTex = 0;
		size = 0;
		valid = false;
	}

	private static void init() {
		String vs = """
				#version 330 core
				layout(location = 0) in vec3 Position;
				layout(location = 1) in vec2 UV0;
				uniform mat4 LightMat;
				uniform vec3 Offset;
				uniform int Depth01;
				out vec2 uv;
				void main() {
				    uv = UV0;
				    gl_Position = LightMat * vec4(Position + Offset, 1.0);
				    if (Depth01 == 1) gl_Position.z = gl_Position.z * 0.5 + 0.5;
				}
				""";
		String fs = """
				#version 330 core
				uniform sampler2D Atlas;
				uniform int AlphaTest;
				in vec2 uv;
				out vec4 fragColor;
				void main() {
				    if (AlphaTest == 1 && texture(Atlas, uv).a < 0.5) discard;
				    fragColor = vec4(1.0);
				}
				""";
		program = link(vs, fs);
		locLight = GL20.glGetUniformLocation(program, "LightMat");
		locOffset = GL20.glGetUniformLocation(program, "Offset");
		locAtlas = GL20.glGetUniformLocation(program, "Atlas");
		locAlpha = GL20.glGetUniformLocation(program, "AlphaTest");
		locDepth01 = GL20.glGetUniformLocation(program, "Depth01");
		vao = GL30.glGenVertexArrays();
		quadIndices = GL15.glGenBuffers();
		var caps = org.lwjgl.opengl.GL.getCapabilities();
		depth01 = (caps.OpenGL45 || caps.GL_ARB_clip_control)
				&& GL11.glGetInteger(org.lwjgl.opengl.ARBClipControl.GL_CLIP_DEPTH_MODE) == org.lwjgl.opengl.ARBClipControl.GL_ZERO_TO_ONE ? 1 : 0;
		VertexFormat format = ChunkSectionLayer.SOLID.vertexFormat();
		if (!format.contains(VertexFormatElement.POSITION) || VertexFormatElement.POSITION.type() != VertexFormatElement.Type.FLOAT) {
			throw new IllegalStateException("unexpected terrain vertex format " + format);
		}
		stride = format.getVertexSize();
		positionAt = format.getOffset(VertexFormatElement.POSITION);
		uvAt = format.contains(VertexFormatElement.UV0) && VertexFormatElement.UV0.type() == VertexFormatElement.Type.FLOAT
				? format.getOffset(VertexFormatElement.UV0) : -1;
		entityVao = GL30.glGenVertexArrays();
		entityVbo = GL15.glGenBuffers();
		try {
			sampler = org.lwjgl.opengl.GL33.glGenSamplers();
			org.lwjgl.opengl.GL33.glSamplerParameteri(sampler, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
			org.lwjgl.opengl.GL33.glSamplerParameteri(sampler, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		} catch (Throwable t) {
			sampler = 0;
		}
		fbo = GL30.glGenFramebuffers();
	}

	private static int link(String vs, String fs) {
		int v = compile(GL20.GL_VERTEX_SHADER, vs);
		int f = compile(GL20.GL_FRAGMENT_SHADER, fs);
		int p = GL20.glCreateProgram();
		GL20.glAttachShader(p, v);
		GL20.glAttachShader(p, f);
		GL20.glLinkProgram(p);
		GL20.glDeleteShader(v);
		GL20.glDeleteShader(f);
		if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
			throw new IllegalStateException("shadow link: " + GL20.glGetProgramInfoLog(p));
		}
		return p;
	}

	private static int compile(int type, String src) {
		int s = GL20.glCreateShader(type);
		GL20.glShaderSource(s, src);
		GL20.glCompileShader(s);
		if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
			String log = GL20.glGetShaderInfoLog(s);
			GL20.glDeleteShader(s);
			throw new IllegalStateException("shadow compile: " + log);
		}
		return s;
	}

	private static void ensureSize(int res) {
		if (size == res && depthTex != 0) return;
		if (depthTex == 0) depthTex = GL11.glGenTextures();
		size = res;
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTex);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL14.GL_DEPTH_COMPONENT24, res, res, 0, GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT, (ByteBuffer) null);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTex, 0);
		GL20.glDrawBuffers(GL11.GL_NONE);
		GL11.glReadBuffer(GL11.GL_NONE);
		int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
		if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
			throw new IllegalStateException("shadow framebuffer incomplete: 0x" + Integer.toHexString(status));
		}
	}

	/**
	 * Renders the shadow map if due. {@code lightDir} points towards the sun (world space).
	 * Returns true if a usable map exists.
	 */
	public static boolean render(Minecraft client, Vector3f lightDir, int resolution, float distance, int interval, boolean leaves,
			float[] entityVerts, int entityCount) {
		if (failure != null) return false;
		if (valid && interval > 1 && (frameCounter++ % interval) != 0) return true;
		try {
			if (program == 0) init();
			ensureSize(resolution);

			var cam = client.gameRenderer.getMainCamera().position();
			originX = (int) Math.floor(cam.x);
			originY = (int) Math.floor(cam.y);
			originZ = (int) Math.floor(cam.z);
			Vector3f center = CENTER.set((float) (cam.x - originX), (float) (cam.y - originY), (float) (cam.z - originZ));

			Vector3f want = DIR.set(lightDir).normalize();
			if (!stableDirSet || want.dot(STABLE_DIR) < TURN_STEP_COS) {
				STABLE_DIR.set(want);
				stableDirSet = true;
			}
			Vector3f dir = STABLE_DIR;
			Vector3f up = Math.abs(dir.y) > 0.99f ? UP.set(1, 0, 0) : UP.set(0, 0, 1);
			Matrix4f view = VIEW.identity().lookAt(dir.x, dir.y, dir.z, 0, 0, 0, up.x, up.y, up.z);
			// Snap the centre to whole shadow texels so the map does not shimmer while moving. The grid
			// is anchored to the world, not to the block origin: snapping relative to the origin moved
			// the whole grid by a fraction of a texel every time the camera crossed a block boundary,
			// which made every shadow edge flicker while walking. Done in double precision.
			Vector4f c = view.transform(C4.set(center, 1f));
			double texel = 2.0 * distance / resolution;
			double ax = view.m00() * cam.x + view.m10() * cam.y + view.m20() * cam.z;
			double ay = view.m01() * cam.x + view.m11() * cam.y + view.m21() * cam.z;
			double ox = view.m00() * (double) originX + view.m10() * (double) originY + view.m20() * (double) originZ;
			double oy = view.m01() * (double) originX + view.m11() * (double) originY + view.m21() * (double) originZ;
			c.x = (float) (Math.floor(ax / texel) * texel - ox + view.m30());
			c.y = (float) (Math.floor(ay / texel) * texel - oy + view.m31());
			float depthRange = Math.max(256f, distance * 3f);
			lightMat.identity()
					.ortho(-distance, distance, -distance, distance, -depthRange, depthRange)
					.translate(-c.x, -c.y, -c.z)
					.mul(view);

			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL11.glViewport(0, 0, resolution, resolution);
			GL11.glEnable(GL11.GL_DEPTH_TEST);
			GL11.glDepthFunc(GL11.GL_LESS);
			GL11.glDepthMask(true);
			GL11.glColorMask(false, false, false, false);
			GL11.glClearDepth(1.0);
			GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
			GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
			GL11.glPolygonOffset(1.5f, 3.0f);
			GL11.glDisable(GL11.GL_CULL_FACE);

			float[] m = lightMat.get(MATRIX);
			int atlas = atlasTexture(client);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
			if (sampler != 0) org.lwjgl.opengl.GL33.glBindSampler(0, sampler);
			int draws = 0;
			GL30.glBindVertexArray(vao);
			drawTerrain(client, ChunkSectionLayer.SOLID, false, m, distance);
			draws += terrainDraws;
			drawTerrain(client, ChunkSectionLayer.CUTOUT, leaves && atlas != 0, m, distance);
			draws += terrainDraws;

			// entities, players and block entities captured during this frame (camera-relative)
			lastEntityQuads = 0;
			if (entityVerts != null && entityCount >= 4) {
				GL20.glUseProgram(program);
				GL20.glUniformMatrix4fv(locLight, false, m);
				GL20.glUniform1i(locAtlas, 0);
				GL20.glUniform1i(locDepth01, depth01);
				GL30.glBindVertexArray(entityVao);
				bindQuadIndices(entityCount / 4);
				GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, entityVbo);
				java.nio.FloatBuffer fbuf = entityStaging(entityCount * 3);
				fbuf.put(entityVerts, 0, entityCount * 3).flip();
				GL15.glBufferData(GL15.GL_ARRAY_BUFFER, fbuf, GL15.GL_STREAM_DRAW);
				GL20.glEnableVertexAttribArray(0);
				GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 12, 0L);
				GL20.glDisableVertexAttribArray(1);
				GL20.glUniform1i(locAlpha, 0);
				GL20.glUniform3f(locOffset, center.x, center.y, center.z);
				int quads = entityCount / 4;
				GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, GL11.GL_UNSIGNED_INT, 0L);
				lastEntityQuads = quads;
				draws++;
			}
			lastDrawCalls = draws;
			valid = true;
			return true;
		} catch (Throwable t) {
			failure = t.getMessage() == null ? t.toString() : t.getMessage();
			valid = false;
			Nitrogenium.LOGGER.error("[Nitrogenium] Shadows disabled", t);
			return false;
		}
	}

	/** One layer of every section the light sees. */
	private static void drawTerrain(Minecraft client, ChunkSectionLayer layer, boolean alphaTest, float[] m, float distance) {
		terrainDraws = 0;
		drawArenas(layer, alphaTest, m);
		if (RegionRenderer.enabled()) return; // every section of these layers lies in an arena
		ShadowSections list = SECTIONS;
		list.collect(client, layer, lightMat, originX, originY, originZ, distance);
		if (list.count == 0) return;
		GL20.glUseProgram(program);
		GL20.glUniformMatrix4fv(locLight, false, m);
		GL20.glUniform1i(locAtlas, 0);
		GL20.glUniform1i(locDepth01, depth01);
		GL20.glUniform1i(locAlpha, alphaTest && uvAt >= 0 ? 1 : 0);
		bindQuadIndices(list.maxQuads);
		GL20.glEnableVertexAttribArray(0);
		if (uvAt >= 0) GL20.glEnableVertexAttribArray(1);
		int bound = 0;
		for (int i = 0; i < list.count; i++) {
			if (list.buffer[i] != bound) {
				bound = list.buffer[i];
				GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, bound);
				GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, stride, positionAt);
				if (uvAt >= 0) GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, stride, uvAt);
			}
			GL20.glUniform3f(locOffset, list.x[i], list.y[i], list.z[i]);
			GL32.glDrawElementsBaseVertex(GL11.GL_TRIANGLES, list.quads[i] * 6, GL11.GL_UNSIGNED_INT, 0L, (int) (list.offset[i] / stride));
		}
		terrainDraws += list.count;
	}

	/** Skipping sections the light does not see is worth a further draw call from this many quads on. */
	private static final int SPLIT_QUADS = 512;

	/** The sections of the region arenas that the light sees, neighbours in one draw. */
	private static void drawArenas(ChunkSectionLayer layer, boolean alphaTest, float[] m) {
		int li = RegionRenderer.arenaIndex(layer), regions = RegionRenderer.regionListSize();
		if (li < 0 || regions == 0) return;
		int longest = 0;
		for (int ri = 0; ri < regions; ri++) {
			RegionArena a = RegionRenderer.regionAt(ri).arenas[li];
			if (a != null && a.buffer != null) longest = Math.max(longest, a.capacity);
		}
		if (longest == 0) return;
		GL20.glUseProgram(program);
		GL20.glUniformMatrix4fv(locLight, false, m);
		GL20.glUniform1i(locAtlas, 0);
		GL20.glUniform1i(locDepth01, depth01);
		bindQuadIndices(longest);
		GL20.glEnableVertexAttribArray(0);
		boolean uvOn = false;
		// half extents of a region and of a section in the light's clip space (x and y rows of the matrix)
		float rowX = Math.abs(m[0]) * 64f + Math.abs(m[4]) * 32f + Math.abs(m[8]) * 64f;
		float rowY = Math.abs(m[1]) * 64f + Math.abs(m[5]) * 32f + Math.abs(m[9]) * 64f;
		float secX = (Math.abs(m[0]) + Math.abs(m[4]) + Math.abs(m[8])) * 9f; // 8 blocks and overhanging models
		float secY = (Math.abs(m[1]) + Math.abs(m[5]) + Math.abs(m[9])) * 9f;
		for (int ri = 0; ri < regions; ri++) {
			Region r = RegionRenderer.regionAt(ri);
			RegionArena a = r.arenas[li];
			if (a == null || a.buffer == null || a.live.isEmpty() || !(a.buffer instanceof GlBuffer gl) || gl.isClosed()) continue;
			float ox = r.originX - originX, oy = r.originY - originY, oz = r.originZ - originZ;
			if (outside(m, ox + 64f, oy + 32f, oz + 64f, rowX + secX, rowY + secY)) continue;
			boolean bound = false;
			int runStart = -1, runEnd = -1;
			for (int si = 0, sn = a.live.size(); si <= sn; si++) {
				ArenaSlice s = si < sn ? a.live.get(si) : null;
				if (s != null) {
					int l = s.localIndex;
					if (outside(m, ox + ((l & 7) << 4) + 8f, oy + ((l >> 6) << 4) + 8f, oz + (((l >> 3) & 7) << 4) + 8f, secX, secY)) continue;
					if (runStart >= 0 && s.offset - runEnd <= SPLIT_QUADS && a.gapIsClean(runEnd, s.offset)) {
						runEnd = s.offset + s.quads;
						continue;
					}
				}
				if (runStart >= 0) {
					if (!bound) {
						bound = true;
						GL20.glUniform3f(locOffset, ox, oy, oz);
						GL20.glUniform1i(locAlpha, alphaTest && a.uvOffset >= 0 ? 1 : 0);
						GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, gl.handle);
						GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, a.vertexStride, a.positionOffset);
						if (a.uvOffset >= 0) {
							if (!uvOn) GL20.glEnableVertexAttribArray(1);
							uvOn = true;
							GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, a.vertexStride, a.uvOffset);
						}
					}
					GL32.glDrawElementsBaseVertex(GL11.GL_TRIANGLES, (runEnd - runStart) * 6, GL11.GL_UNSIGNED_INT, 0L, runStart * 4);
					terrainDraws++;
				}
				if (s != null) {
					runStart = s.offset;
					runEnd = s.offset + s.quads;
				}
			}
		}
	}

	private static boolean outside(float[] m, float x, float y, float z, float ex, float ey) {
		float lx = m[0] * x + m[4] * y + m[8] * z + m[12], ly = m[1] * x + m[5] * y + m[9] * z + m[13];
		return Math.abs(lx) > 1f + ex || Math.abs(ly) > 1f + ey;
	}

	/** Index buffer 0 1 2 2 3 0, 4 5 6 6 7 4... for at least {@code quads} quads, bound to the current vertex array. */
	private static void bindQuadIndices(int quads) {
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, quadIndices);
		if (quads <= quadIndexCapacity) return;
		int n = Math.max(quads, Math.max(16_384, quadIndexCapacity * 2));
		java.nio.IntBuffer b = org.lwjgl.system.MemoryUtil.memAllocInt(n * 6);
		try {
			for (int q = 0; q < n; q++) {
				int v = q * 4;
				b.put(v).put(v + 1).put(v + 2).put(v + 2).put(v + 3).put(v);
			}
			b.flip();
			GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, b, GL15.GL_STATIC_DRAW);
		} finally {
			org.lwjgl.system.MemoryUtil.memFree(b);
		}
		quadIndexCapacity = n;
	}

	/**
	 * Native staging buffer for the captured entity vertices, reused every frame instead of a
	 * malloc/free pair per frame. It only grows, and is bounded by EntityCapture's own cap
	 * (240k vertices, under 3 MB); it lives as long as the game, like the shadow map itself.
	 */
	private static java.nio.FloatBuffer entityStaging;

	private static java.nio.FloatBuffer entityStaging(int floats) {
		java.nio.FloatBuffer b = entityStaging;
		if (b == null || b.capacity() < floats) {
			int size = Math.max(floats, b == null ? 3 * 16_384 : b.capacity() * 2);
			b = b == null ? org.lwjgl.system.MemoryUtil.memAllocFloat(size) : org.lwjgl.system.MemoryUtil.memRealloc(b, size);
			entityStaging = b;
		}
		b.clear();
		return b;
	}

	private static int atlasTexture(Minecraft client) {
		try {
			return client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTexture() instanceof GlTexture gl ? gl.glId() : 0;
		} catch (Throwable t) {
			return 0;
		}
	}
}
