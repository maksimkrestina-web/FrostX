package dev.nitrogenium.render.post;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.EntityType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.LightType;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

/**
 * Light overlay: a cross on every block top where hostile mobs can spawn (block light 0 since
 * 1.18). Red: dark at any time. Yellow: lit only by the sky, so mobs spawn there at night.
 * The scan runs on the client tick every half second; drawing is one small raw-GL pass into the
 * world framebuffer with depth test, right after the world (before the hand), state saved and
 * restored like the built-in shaders.
 */
public final class LightOverlay {
	private static final int RADIUS = 16, UP = 6, DOWN = 12;
	private static final float W = 0.045f, INSET = 0.18f, LIFT = 0.02f, LINE = 0.035f;

	// geometry of the last scan; reused between scans (render thread: client ticks run on it too)
	private static final FloatList RED = new FloatList(), YELLOW = new FloatList(), ICE = new FloatList(), VIOLET = new FloatList();
	private static final Matrix4f VIEW_PROJ = new Matrix4f();
	private static final float[] VIEW_PROJ_ARRAY = new float[16];
	private static int redVerts, yellowVerts, iceVerts, violetVerts;
	private static int originX, originY, originZ;
	private static int ticks;
	private static boolean dirty;

	private static GlProgram program;
	private static int vao, vbo, fbo;
	private static boolean broken;
	private static FloatBuffer staging;
	private static int stagingFloats;

	private LightOverlay() {
	}

	// ---------------------------------------------------------------- scan (client tick)

	public static void onTick(MinecraftClient client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean spawn = cfg.lightOverlay, chunks = cfg.chunkBorders;
		if ((!spawn && !chunks) || client.world == null || client.player == null) {
			redVerts = yellowVerts = iceVerts = violetVerts = 0;
			return;
		}
		if (++ticks % 10 != 0) return;
		ClientWorld world = client.world;
		BlockPos center = client.player.getBlockPos();
		originX = center.getX();
		originY = center.getY();
		originZ = center.getZ();
		RED.clear();
		YELLOW.clear();
		ICE.clear();
		VIOLET.clear();
		if (spawn) scanSpawns(world, RED, YELLOW);
		if (chunks) chunkBorders(ICE, VIOLET);
		redVerts = RED.n / 3;
		yellowVerts = YELLOW.n / 3;
		iceVerts = ICE.n / 3;
		violetVerts = VIOLET.n / 3;
		dirty = true;
	}

	/** Leaving the world: give back the scan buffers (they grow with the busiest scan seen). */
	public static void reset() {
		redVerts = yellowVerts = iceVerts = violetVerts = 0;
		RED.shrink();
		YELLOW.shrink();
		ICE.shrink();
		VIOLET.shrink();
		dirty = true;
	}

	private static void scanSpawns(ClientWorld world, FloatList r, FloatList y) {
		BlockPos.Mutable pos = new BlockPos.Mutable(), below = new BlockPos.Mutable();
		for (int dx = -RADIUS; dx <= RADIUS; dx++) {
			for (int dz = -RADIUS; dz <= RADIUS; dz++) {
				if (dx * dx + dz * dz > RADIUS * RADIUS) continue;
				for (int dy = UP; dy >= -DOWN; dy--) {
					pos.set(originX + dx, originY + dy, originZ + dz);
					below.set(pos.getX(), pos.getY() - 1, pos.getZ());
					BlockState at = world.getBlockState(pos);
					if (!at.getCollisionShape(world, pos).isEmpty() || !at.getFluidState().isEmpty()) continue;
					BlockState ground = world.getBlockState(below);
					if (!ground.isSideSolidFullSquare(world, below, Direction.UP)) continue;
					if (!ground.allowsSpawning(world, below, EntityType.ZOMBIE)) continue;
					if (world.getLightLevel(LightType.BLOCK, pos) > 0) continue;
					cross(world.getLightLevel(LightType.SKY, pos) > 0 ? y : r, dx, dy, dz);
				}
			}
		}
	}

	/**
	 * Chunk borders: the current chunk's edges as ice lines every 4 blocks of height (±16 around the
	 * player) plus its corner posts; the corners of the eight neighbours as violet posts.
	 */
	private static void chunkBorders(FloatList ice, FloatList violet) {
		int cx0 = (originX >> 4) << 4, cz0 = (originZ >> 4) << 4;
		float x0 = cx0 - originX, z0 = cz0 - originZ, x1 = x0 + 16, z1 = z0 + 16;
		for (int dy = -16; dy <= 16; dy += 4) {
			float yy = dy;
			hLine(ice, x0, z0, x1, z0, yy);
			hLine(ice, x0, z1, x1, z1, yy);
			hLine(ice, x0, z0, x0, z1, yy);
			hLine(ice, x1, z0, x1, z1, yy);
		}
		post(ice, x0, z0, -16, 17);
		post(ice, x1, z0, -16, 17);
		post(ice, x0, z1, -16, 17);
		post(ice, x1, z1, -16, 17);
		for (int i = -1; i <= 2; i++) {
			for (int j = -1; j <= 2; j++) {
				boolean own = (i == 0 || i == 1) && (j == 0 || j == 1);
				if (!own) post(violet, x0 + i * 16, z0 + j * 16, -16, 17);
			}
		}
	}

	/** Horizontal line in a vertical wall plane (thin strip, visible from both sides). */
	private static void hLine(FloatList out, float x0, float z0, float x1, float z1, float y) {
		float a = y - LINE, b = y + LINE;
		out.tri(x0, a, z0, x1, a, z1, x1, b, z1);
		out.tri(x0, a, z0, x1, b, z1, x0, b, z0);
	}

	/** Vertical post: two crossing thin strips. */
	private static void post(FloatList out, float x, float z, float y0, float y1) {
		float w = LINE * 1.4f;
		out.tri(x - w, y0, z, x + w, y0, z, x + w, y1, z);
		out.tri(x - w, y0, z, x + w, y1, z, x - w, y1, z);
		out.tri(x, y0, z - w, x, y0, z + w, x, y1, z + w);
		out.tri(x, y0, z - w, x, y1, z + w, x, y1, z - w);
	}

	/** Two thin diagonal quads (an X) on the top of the block below (dx, dy, dz). */
	private static void cross(FloatList out, int dx, int dy, int dz) {
		float y = dy + LIFT;
		float a = INSET, b = 1f - INSET;
		quad(out, dx + a, dz + a, dx + b, dz + b, y);
		quad(out, dx + a, dz + b, dx + b, dz + a, y);
	}

	private static void quad(FloatList out, float x0, float z0, float x1, float z1, float y) {
		// thin rectangle along (x0,z0)-(x1,z1), W wide
		float lx = x1 - x0, lz = z1 - z0;
		float len = (float) Math.sqrt(lx * lx + lz * lz);
		float nx = -lz / len * W, nz = lx / len * W;
		out.tri(x0 - nx, y, z0 - nz, x0 + nx, y, z0 + nz, x1 + nx, y, z1 + nz);
		out.tri(x0 - nx, y, z0 - nz, x1 + nx, y, z1 + nz, x1 - nx, y, z1 - nz);
	}

	// ---------------------------------------------------------------- draw (render thread)

	/** Right after the world is drawn. */
	public static void render(MinecraftClient client, Matrix4f[] matrices) {
		if (broken || redVerts + yellowVerts + iceVerts + violetVerts == 0) return;
		Framebuffer fb = client.getFramebuffer();
		if (fb.getColorAttachment() == null || fb.getDepthAttachment() == null) return;
		Matrix4f proj = null, viewRot = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (viewRot == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) viewRot = m;
		}
		if (proj == null) return;
		Matrix4f vp = VIEW_PROJ.set(proj);
		if (viewRot != null) vp.mul(viewRot);
		var cam = client.gameRenderer.getCamera().getCameraPos();
		PostProcessor.save(1);
		try {
			if (program == null) init();
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, ((GlTexture) fb.getColorAttachment()).getGlId(), 0);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, ((GlTexture) fb.getDepthAttachment()).getGlId(), 0);
			if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
				throw new IllegalStateException("light overlay framebuffer incomplete");
			}
			GL11.glViewport(0, 0, fb.textureWidth, fb.textureHeight);
			GL11.glEnable(GL11.GL_DEPTH_TEST);
			GL11.glDepthFunc(GL11.GL_LEQUAL);
			GL20.glUseProgram(program.id);
			program.set("ViewProj", vp.get(VIEW_PROJ_ARRAY));
			program.set("Offset", (float) (originX - cam.x), (float) (originY - cam.y), (float) (originZ - cam.z));
			GL30.glBindVertexArray(vao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
			if (dirty) {
				upload();
				dirty = false;
			}
			GL20.glEnableVertexAttribArray(0);
			GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 12, 0L);
			// the menu palette: rose = dangerous, amber = only at night, ice / violet = chunk lines
			int first = 0;
			first = drawSet(first, redVerts, 0xF43F5E);
			first = drawSet(first, yellowVerts, 0xF59E0B);
			first = drawSet(first, iceVerts, 0x7DD3FC);
			drawSet(first, violetVerts, 0xA78BFA);
			// detach: the textures belong to the game and may be recreated (resize)
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, 0, 0);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
		} catch (Throwable t) {
			broken = true;
			Nitrogenium.LOGGER.error("[Nitrogenium] Light overlay disabled", t);
		} finally {
			PostProcessor.restore();
		}
	}

	private static int drawSet(int first, int count, int rgb) {
		if (count > 0) {
			program.set("Color", ((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f);
			GL11.glDrawArrays(GL11.GL_TRIANGLES, first, count);
		}
		return first + count;
	}

	private static void upload() {
		int floats = RED.n + YELLOW.n + ICE.n + VIOLET.n;
		if (staging == null || stagingFloats < floats) {
			if (staging != null) MemoryUtil.memFree(staging);
			stagingFloats = Math.max(floats, 4096);
			staging = MemoryUtil.memAllocFloat(stagingFloats);
		}
		staging.clear();
		staging.put(RED.a, 0, RED.n).put(YELLOW.a, 0, YELLOW.n).put(ICE.a, 0, ICE.n).put(VIOLET.a, 0, VIOLET.n).flip();
		GL15.glBufferData(GL15.GL_ARRAY_BUFFER, staging, GL15.GL_DYNAMIC_DRAW);
	}

	private static void init() {
		String vs = """
				#version 330 core
				layout(location = 0) in vec3 Position;
				uniform mat4 ViewProj;
				uniform vec3 Offset;
				void main() {
				    gl_Position = ViewProj * vec4(Position + Offset, 1.0);
				}
				""";
		String fs = """
				#version 330 core
				uniform vec3 Color;
				out vec4 fragColor;
				void main() {
				    fragColor = vec4(Color, 1.0);
				}
				""";
		program = GlProgram.create("light_overlay", vs, fs);
		vao = GL30.glGenVertexArrays();
		vbo = GL15.glGenBuffers();
		fbo = GL30.glGenFramebuffers();
		dirty = true;
	}

	/** Growable float array without boxing; one triangle per call, no varargs array. */
	private static final class FloatList {
		private static final int INITIAL = 1024;
		private float[] a = new float[INITIAL];
		private int n;

		void clear() {
			n = 0;
		}

		void shrink() {
			n = 0;
			if (a.length > INITIAL) a = new float[INITIAL];
		}

		void tri(float x0, float y0, float z0, float x1, float y1, float z1, float x2, float y2, float z2) {
			if (n + 9 > a.length) a = java.util.Arrays.copyOf(a, Math.max(a.length * 2, n + 9));
			float[] d = a;
			int i = n;
			d[i] = x0;
			d[i + 1] = y0;
			d[i + 2] = z0;
			d[i + 3] = x1;
			d[i + 4] = y1;
			d[i + 5] = z1;
			d[i + 6] = x2;
			d[i + 7] = y2;
			d[i + 8] = z2;
			n = i + 9;
		}
	}
}
