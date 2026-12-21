package dev.nitrogenium.render.region;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.Nitrogenium;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GlGpuBuffer;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.texture.SpriteAtlasTexture;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/**
 * Sun shadow map drawn straight from the region arenas (solid and cutout layers) with raw GL:
 * an orthographic depth render from the sun around the camera. The post chain then reconstructs
 * each pixel's position from depth and compares it with this map (deferred shadows), so the
 * game's own shaders stay untouched. Caller saves and restores GL state.
 */
public final class ShadowRenderer {
	private static int program, vao, fbo, depthTex, size, sampler, entityVao, entityVbo;
	private static int locLight, locOffset, locAtlas, locAlpha;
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
				out vec2 uv;
				void main() {
				    uv = UV0;
				    gl_Position = LightMat * vec4(Position + Offset, 1.0);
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
		int v = compile(GL20.GL_VERTEX_SHADER, vs);
		int f = compile(GL20.GL_FRAGMENT_SHADER, fs);
		program = GL20.glCreateProgram();
		GL20.glAttachShader(program, v);
		GL20.glAttachShader(program, f);
		GL20.glLinkProgram(program);
		GL20.glDeleteShader(v);
		GL20.glDeleteShader(f);
		if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
			throw new IllegalStateException("shadow link: " + GL20.glGetProgramInfoLog(program));
		}
		locLight = GL20.glGetUniformLocation(program, "LightMat");
		locOffset = GL20.glGetUniformLocation(program, "Offset");
		locAtlas = GL20.glGetUniformLocation(program, "Atlas");
		locAlpha = GL20.glGetUniformLocation(program, "AlphaTest");
		vao = GL30.glGenVertexArrays();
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
	public static boolean render(MinecraftClient client, Vector3f lightDir, int resolution, float distance, int interval, boolean leaves,
			float[] entityVerts, int entityCount) {
		if (failure != null) return false;
		if (!RegionRenderer.enabled()) {
			valid = false;
			return false;
		}
		if (valid && interval > 1 && (frameCounter++ % interval) != 0) return true;
		try {
			if (program == 0) init();
			ensureSize(resolution);

			var cam = client.gameRenderer.getCamera().getCameraPos();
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

			GL20.glUseProgram(program);
			float[] m = lightMat.get(MATRIX);
			GL20.glUniformMatrix4fv(locLight, false, m);
			int atlas = atlasTexture(client);
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
			if (sampler != 0) org.lwjgl.opengl.GL33.glBindSampler(0, sampler);
			GL20.glUniform1i(locAtlas, 0);

			RenderSystem.ShapeIndexBuffer seq = RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS);
			int maxQuads = entityCount / 4;
			for (int ri = 0, rn = RegionRenderer.regionListSize(); ri < rn; ri++) {
				Region r = RegionRenderer.regionAt(ri);
				for (RegionArena a : r.arenas) {
					// highest quad actually drawn (live slices are sorted by offset), not the arena's capacity:
					// the shared index buffer only has to reach that far
					if (a != null && !a.live.isEmpty()) {
						ArenaSlice last = a.live.get(a.live.size() - 1);
						maxQuads = Math.max(maxQuads, last.offset + last.quads);
					}
				}
			}
			if (maxQuads == 0) {
				valid = true;
				lastEntityQuads = 0;
				return true;
			}
			var indexBuffer = seq.getIndexBuffer(maxQuads * 6);
			boolean intIndices = seq.getIndexType() == VertexFormat.IndexType.INT;
			int indexType = intIndices ? GL11.GL_UNSIGNED_INT : GL11.GL_UNSIGNED_SHORT;
			int indexSize = intIndices ? 4 : 2;

			GL30.glBindVertexArray(vao);
			GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, ((GlGpuBuffer) indexBuffer).id);
			GL20.glEnableVertexAttribArray(0);

			float reach = distance + 128f;
			int draws = 0;
			// layer by layer: the alpha-test switch and the UV attribute change twice per frame, not per region
			for (int li = 0; li < RegionRenderer.ARENA_LAYERS; li++) {
				boolean alphaLayer = li == 1 && leaves && atlas != 0;
				int boundAlpha = -1, boundUv = -1;
				for (int ri = 0, rn = RegionRenderer.regionListSize(); ri < rn; ri++) {
					Region r = RegionRenderer.regionAt(ri);
					RegionArena a = r.arenas[li];
					if (a == null || a.buffer == null || a.live.isEmpty() || a.buffer.isClosed()) continue;
					// regions overlapping the shadow box (horizontally) around the camera
					float rx0 = r.originX - originX, rz0 = r.originZ - originZ;
					float rx1 = rx0 + Region.SIZE_X * 16, rz1 = rz0 + Region.SIZE_Z * 16;
					if (rx1 < center.x - reach || rx0 > center.x + reach || rz1 < center.z - reach || rz0 > center.z + reach) continue;
					GL20.glUniform3f(locOffset, r.originX - originX, r.originY - originY, r.originZ - originZ);
					int alpha = alphaLayer && a.uvOffset >= 0 ? 1 : 0;
					if (alpha != boundAlpha) {
						GL20.glUniform1i(locAlpha, alpha);
						boundAlpha = alpha;
					}
					GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, ((GlGpuBuffer) a.buffer).id);
					GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, a.vertexStride, a.positionOffset);
					int uv = a.uvOffset >= 0 ? 1 : 0;
					if (uv == 1) GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, a.vertexStride, a.uvOffset);
					if (uv != boundUv) {
						if (uv == 1) GL20.glEnableVertexAttribArray(1);
						else GL20.glDisableVertexAttribArray(1);
						boundUv = uv;
					}
					// every live section is drawn: runs continue across other sections and across freed
					// space that holds zeros (a zeroed quad draws nothing); only stale holes split a run
					int runStart = -1, runEnd = -1;
					for (int si = 0, sn = a.live.size(); si < sn; si++) {
						ArenaSlice s = a.live.get(si);
						if (runStart >= 0 && (s.offset == runEnd || a.gapIsClean(runEnd, s.offset))) {
							runEnd = s.offset + s.quads;
							continue;
						}
						if (runStart >= 0) {
							GL11.glDrawElements(GL11.GL_TRIANGLES, (runEnd - runStart) * 6, indexType, (long) runStart * 6 * indexSize);
							draws++;
						}
						runStart = s.offset;
						runEnd = s.offset + s.quads;
					}
					if (runStart >= 0) {
						GL11.glDrawElements(GL11.GL_TRIANGLES, (runEnd - runStart) * 6, indexType, (long) runStart * 6 * indexSize);
						draws++;
					}
				}
			}
			// entities, players and block entities captured during this frame (camera-relative)
			lastEntityQuads = 0;
			if (entityVerts != null && entityCount >= 4) {
				GL30.glBindVertexArray(entityVao);
				GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, ((GlGpuBuffer) indexBuffer).id);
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
				GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, indexType, 0L);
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

	private static int atlasTexture(MinecraftClient client) {
		try {
			AbstractTexture tex = client.getTextureManager().getTexture(SpriteAtlasTexture.BLOCK_ATLAS_TEXTURE);
			return tex != null && tex.getGlTexture() instanceof GlTexture gl ? gl.getGlId() : 0;
		} catch (Throwable t) {
			return 0;
		}
	}
}
