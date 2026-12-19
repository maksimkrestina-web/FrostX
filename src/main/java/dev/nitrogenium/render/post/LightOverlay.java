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
	private static final float W = 0.06f, INSET = 0.15f, LIFT = 0.02f;

	private static float[] red = new float[0], yellow = new float[0];
	private static int redVerts, yellowVerts;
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
		if (!NitrogeniumConfig.get().lightOverlay || client.world == null || client.player == null) {
			redVerts = yellowVerts = 0;
			return;
		}
		if (++ticks % 10 != 0) return;
		ClientWorld world = client.world;
		BlockPos center = client.player.getBlockPos();
		originX = center.getX();
		originY = center.getY();
		originZ = center.getZ();
		FloatList r = new FloatList(), y = new FloatList();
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
		red = r.toArray();
		yellow = y.toArray();
		redVerts = red.length / 3;
		yellowVerts = yellow.length / 3;
		dirty = true;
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
		if (broken || redVerts + yellowVerts == 0 || !NitrogeniumConfig.get().lightOverlay) return;
		Framebuffer fb = client.getFramebuffer();
		if (fb.getColorAttachment() == null || fb.getDepthAttachment() == null) return;
		Matrix4f proj = null, viewRot = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (viewRot == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) viewRot = m;
		}
		if (proj == null) return;
		Matrix4f vp = new Matrix4f(proj);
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
			program.set("ViewProj", vp.get(new float[16]));
			program.set("Offset", (float) (originX - cam.x), (float) (originY - cam.y), (float) (originZ - cam.z));
			GL30.glBindVertexArray(vao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
			if (dirty) {
				upload();
				dirty = false;
			}
			GL20.glEnableVertexAttribArray(0);
			GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, 12, 0L);
			if (redVerts > 0) {
				program.set("Color", 1f, 0.2f, 0.15f);
				GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, redVerts);
			}
			if (yellowVerts > 0) {
				program.set("Color", 1f, 0.85f, 0.1f);
				GL11.glDrawArrays(GL11.GL_TRIANGLES, redVerts, yellowVerts);
			}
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

	private static void upload() {
		int floats = red.length + yellow.length;
		if (staging == null || stagingFloats < floats) {
			if (staging != null) MemoryUtil.memFree(staging);
			stagingFloats = Math.max(floats, 4096);
			staging = MemoryUtil.memAllocFloat(stagingFloats);
		}
		staging.clear();
		staging.put(red).put(yellow).flip();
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

	/** Growable float array without boxing. */
	private static final class FloatList {
		private float[] a = new float[1024];
		private int n;

		void tri(float... v) {
			if (n + v.length > a.length) a = java.util.Arrays.copyOf(a, Math.max(a.length * 2, n + v.length));
			System.arraycopy(v, 0, a, n, v.length);
			n += v.length;
		}

		float[] toArray() {
			return java.util.Arrays.copyOf(a, n);
		}
	}
}
