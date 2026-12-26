package dev.nitrogenium.render.post;

import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Marks on the ground where monsters can appear (no lamp reaches there): red ones at any time, yellow ones only at night. And the
 * edges of chunks as lines.
 * <p>
 * Around the player there are some 850 columns of blocks. Every tick looks through {@link #SLICE} of them, the nearest first and then
 * all over again, so the work is spread evenly and a new torch is seen within half a second. What was found is kept as bits, by
 * height, and only if it has changed the marks are made anew. They are drawn right after the world, before the hand, into its picture.
 */
public final class LightOverlay {
	private static final int REACH = 16, UP = 6, DOWN = 12, HEIGHTS = UP + DOWN + 1, RING = 40, SLICE = 128;
	/** x, y, z, place across and along the mark, whether it is a line, colour and strength. */
	private static final int STRIDE = 10;

	/** The columns by distance, x and z from the player. */
	private static final byte[] WAY;

	static {
		int n = 0;
		int[] all = new int[(REACH * 2 + 1) * (REACH * 2 + 1)];
		for (int x = -REACH; x <= REACH; x++) for (int z = -REACH; z <= REACH; z++) if (x * x + z * z <= REACH * REACH) all[n++] = x * x + z * z << 16 | x + REACH << 8 | z + REACH;
		Arrays.sort(all, 0, n);
		WAY = new byte[n * 2];
		for (int i = 0; i < n; i++) {
			WAY[i * 2] = (byte) ((all[i] >> 8 & 255) - REACH);
			WAY[i * 2 + 1] = (byte) ((all[i] & 255) - REACH);
		}
	}

	/** What is known, by place modulo {@link #RING}: which column, its lowest height, and a bit for each height: dark always, dark at night. */
	private static final long[] COLUMN = new long[RING * RING];
	private static final int[] LOW = new int[RING * RING], DARK = new int[RING * RING], NIGHT = new int[RING * RING];

	private static int next, waited;
	private static ClientLevel world;
	private static boolean stale, lastSpawn, lastChunks;
	private static int madeX, madeY, madeZ;

	private static float[] data = new float[4096];
	private static int size, vertices;
	private static boolean send;
	private static FloatBuffer staging;
	private static GlProgram program;
	private static int vao, vbo, fbo;
	private static boolean broken;
	private static final Matrix4f VIEW_PROJ = new Matrix4f();
	private static final float[] MATRIX = new float[16];

	private LightOverlay() {
	}

	// ---------------------------------------------------------------- looking for dark places

	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean spawn = cfg.lightOverlay, chunks = cfg.chunkBorders;
		if (!spawn && !chunks || client.level == null || client.player == null) {
			if (world != null) reset();
			return;
		}
		if (world != client.level) {
			reset();
			world = client.level;
		}
		BlockPos at = client.player.blockPosition();
		int px = at.getX(), py = at.getY(), pz = at.getZ();
		if (spawn) look(px, py, pz);
		waited++;
		boolean moved = px != madeX || py != madeY || pz != madeZ || spawn != lastSpawn || chunks != lastChunks;
		// not at every step of somebody who runs
		if (!moved && !stale || waited < 4) return;
		waited = 0;
		stale = false;
		lastSpawn = spawn;
		lastChunks = chunks;
		madeX = px;
		madeY = py;
		madeZ = pz;
		size = 0;
		if (spawn) marks();
		if (chunks) borders();
		vertices = size / STRIDE;
		send = true;
	}

	private static int ring(int x, int z) {
		return Math.floorMod(x, RING) * RING + Math.floorMod(z, RING);
	}

	private static long column(int x, int z) {
		return (long) x << 32 | z & 0xffffffffL;
	}

	private static void look(int px, int py, int pz) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int low = py - DOWN;
		for (int n = 0; n < SLICE; n++) {
			if (next >= WAY.length / 2) next = 0;
			int x = px + WAY[next * 2], z = pz + WAY[next * 2 + 1];
			next++;
			int dark = 0, night = 0;
			BlockState ground = world.getBlockState(pos.set(x, low - 1, z));
			for (int h = 0; h < HEIGHTS; h++) {
				pos.set(x, low + h, z);
				BlockState here = world.getBlockState(pos);
				if (!ground.isAir() && here.getFluidState().isEmpty() && (here.isAir() || here.getCollisionShape(world, pos).isEmpty()) && world.getBrightness(LightLayer.BLOCK, pos) == 0) {
					pos.setY(low + h - 1);
					if (ground.isFaceSturdy(world, pos, Direction.UP) && ground.isValidSpawn(world, pos, EntityTypes.ZOMBIE)) {
						pos.setY(low + h);
						if (world.getBrightness(LightLayer.SKY, pos) > 0) night |= 1 << h;
						else dark |= 1 << h;
					}
				}
				ground = here;
			}
			int i = ring(x, z);
			if (COLUMN[i] == column(x, z) && LOW[i] == low && DARK[i] == dark && NIGHT[i] == night) continue;
			COLUMN[i] = column(x, z);
			LOW[i] = low;
			DARK[i] = dark;
			NIGHT[i] = night;
			stale = true;
		}
	}

	/** Leaving the world, or switched off. */
	public static void reset() {
		world = null;
		vertices = size = next = 0;
		waited = 10;
		madeY = Integer.MIN_VALUE;
		Arrays.fill(LOW, Integer.MIN_VALUE);
		Arrays.fill(DARK, 0);
		Arrays.fill(NIGHT, 0);
		if (data.length > 4096) data = new float[4096];
	}

	// ---------------------------------------------------------------- shapes

	private static void vertex(float x, float y, float z, float u, float v, float line, int rgb, float a) {
		if (size + STRIDE > data.length) data = Arrays.copyOf(data, data.length * 2);
		float[] d = data;
		int i = size;
		d[i] = x;
		d[i + 1] = y;
		d[i + 2] = z;
		d[i + 3] = u;
		d[i + 4] = v;
		d[i + 5] = line;
		d[i + 6] = (rgb >> 16 & 255) / 255f;
		d[i + 7] = (rgb >> 8 & 255) / 255f;
		d[i + 8] = (rgb & 255) / 255f;
		d[i + 9] = a;
		size = i + STRIDE;
	}

	/** Paler towards the edge of what is looked at, so that it does not end all at once. */
	private static float strength(int x, int z) {
		double far = Math.sqrt(x * x + z * z) / REACH;
		return (float) Math.max(0, Math.min(1, (1.03 - far) * 4));
	}

	private static void marks() {
		for (int i = 0; i < WAY.length; i += 2) {
			int dx = WAY[i], dz = WAY[i + 1], x = madeX + dx, z = madeZ + dz, at = ring(x, z);
			if (COLUMN[at] != column(x, z) || (DARK[at] | NIGHT[at]) == 0) continue;
			for (int h = 0; h < HEIGHTS; h++) {
				boolean always = (DARK[at] >> h & 1) != 0;
				if (!always && (NIGHT[at] >> h & 1) == 0) continue;
				int y = LOW[at] + h - madeY;
				if (y < -DOWN || y > UP) continue;
				mark(dx, y + 0.02f, dz, always ? CryoTheme.ROSE : CryoTheme.AMBER, strength(dx, dz));
			}
		}
	}

	private static void mark(float x, float y, float z, int rgb, float a) {
		vertex(x, y, z, -1, -1, 0, rgb, a);
		vertex(x, y, z + 1, -1, 1, 0, rgb, a);
		vertex(x + 1, y, z + 1, 1, 1, 0, rgb, a);
		vertex(x, y, z, -1, -1, 0, rgb, a);
		vertex(x + 1, y, z + 1, 1, 1, 0, rgb, a);
		vertex(x + 1, y, z, 1, -1, 0, rgb, a);
	}

	/** The chunk one is in: its four walls as a grid that fades above and below; the corners of those around it as posts. */
	private static void borders() {
		int x0 = (madeX >> 4 << 4) - madeX, z0 = (madeZ >> 4 << 4) - madeZ, own = CryoTheme.ICE, other = CryoTheme.VIOLET;
		// at whole heights: so one sees where a section of the world begins
		int first = Math.floorDiv(madeY - 14, 4) * 4 - madeY;
		for (int y = first; y <= 18; y += 4) {
			float a = 1f - Math.abs(y - 1) / 20f;
			boolean section = (y + madeY & 15) == 0;
			if (a <= 0f) continue;
			a *= section ? 1f : 0.45f;
			for (int side = 0; side < 4; side++) {
				float ax = x0 + (side == 1 ? 16 : 0), az = z0 + (side == 3 ? 16 : 0), bx = side < 2 ? ax : x0 + 16, bz = side < 2 ? z0 + 16 : az;
				strip(ax, y, az, bx, y, bz, 0, 1, 0, section ? 0.07f : 0.045f, own, a, a);
			}
		}
		for (int i = 0; i <= 16; i += 4) {
			boolean corner = i == 0 || i == 16;
			for (int side = 0; side < 4; side++) {
				if (corner && side > 1) continue;
				float x = side == 0 ? x0 : side == 1 ? x0 + 16 : x0 + i, z = side < 2 ? z0 + i : side == 2 ? z0 : z0 + 16;
				post(x, z, corner ? 0.08f : 0.045f, own, corner ? 1f : 0.45f);
			}
		}
		for (int i = -1; i <= 2; i++) for (int j = -1; j <= 2; j++) if (i < 0 || i > 1 || j < 0 || j > 1) post(x0 + i * 16, z0 + j * 16, 0.08f, other, 0.8f);
	}

	private static void post(float x, float z, float wide, int rgb, float a) {
		strip(x, 1, z, x, 20, z, 1, 0, 0, wide, rgb, a, 0f);
		strip(x, 1, z, x, -18, z, 1, 0, 0, wide, rgb, a, 0f);
		strip(x, 1, z, x, 20, z, 0, 0, 1, wide, rgb, a, 0f);
		strip(x, 1, z, x, -18, z, 0, 0, 1, wide, rgb, a, 0f);
	}

	/** From one point to another, as wide as given in the direction of (wx, wy, wz) to both sides, its strength going from a to b. */
	private static void strip(float x0, float y0, float z0, float x1, float y1, float z1, float wx, float wy, float wz, float wide, int rgb, float a, float b) {
		wx *= wide;
		wy *= wide;
		wz *= wide;
		vertex(x0 - wx, y0 - wy, z0 - wz, 0, -1, 1, rgb, a);
		vertex(x0 + wx, y0 + wy, z0 + wz, 0, 1, 1, rgb, a);
		vertex(x1 + wx, y1 + wy, z1 + wz, 0, 1, 1, rgb, b);
		vertex(x0 - wx, y0 - wy, z0 - wz, 0, -1, 1, rgb, a);
		vertex(x1 + wx, y1 + wy, z1 + wz, 0, 1, 1, rgb, b);
		vertex(x1 - wx, y1 - wy, z1 - wz, 0, -1, 1, rgb, b);
	}

	// ---------------------------------------------------------------- drawing

	/** Render thread, right after the world. */
	public static void render(Minecraft client, Matrix4f[] matrices) {
		if (broken || !dev.nitrogenium.compat.GlContext.available() || vertices == 0) return;
		RenderTarget fb = client.gameRenderer.mainRenderTarget();
		if (fb.getColorTexture() == null || fb.getDepthTexture() == null) return;
		Matrix4f proj = null, view = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (view == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) view = m;
		}
		if (proj == null) return;
		VIEW_PROJ.set(proj);
		if (view != null) VIEW_PROJ.mul(view);
		var cam = client.gameRenderer.mainCamera().position();
		GlState.save(1);
		try {
			if (program == null) init();
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, ((GlTexture) fb.getColorTexture()).glId(), 0);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, ((GlTexture) fb.getDepthTexture()).glId(), 0);
			if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("no picture to draw the marks into");
			GL11.glViewport(0, 0, fb.width, fb.height);
			GlState.markCapsChanged();
			GL11.glEnable(GL11.GL_DEPTH_TEST);
			GL11.glDepthFunc(dev.nitrogenium.compat.DepthConvention.NEARER_OR_EQUAL);
			GlState.over();
			GL20.glUseProgram(program.id);
			program.set("ViewProj", VIEW_PROJ.get(MATRIX));
			program.set("Linear", dev.nitrogenium.render.light.Lighting.drawing() ? 1 : 0);
			program.set("Table", dev.nitrogenium.render.light.LightPasses.TABLE);
			program.set("Offset", (float) (madeX - cam.x), (float) (madeY - cam.y), (float) (madeZ - cam.z));
			GL30.glBindVertexArray(vao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
			if (send) {
				if (staging == null || staging.capacity() < size) {
					if (staging != null) MemoryUtil.memFree(staging);
					staging = MemoryUtil.memAllocFloat(data.length);
				}
				staging.clear();
				staging.put(data, 0, size).flip();
				GL15.glBufferData(GL15.GL_ARRAY_BUFFER, staging, GL15.GL_DYNAMIC_DRAW);
				send = false;
			}
			for (int i = 0; i < 3; i++) GL20.glEnableVertexAttribArray(i);
			GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, STRIDE * 4, 0L);
			GL20.glVertexAttribPointer(1, 3, GL11.GL_FLOAT, false, STRIDE * 4, 12L);
			GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, STRIDE * 4, 24L);
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, vertices);
			// they belong to the game, which makes new ones when the window changes
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, 0, 0);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
		} catch (Throwable t) {
			broken = true;
			Nitrogenium.LOGGER.error("[Nitrogenium] The marks for dark places are off", t);
			dev.nitrogenium.core.Faults.report("light_overlay");
		} finally {
			GlState.replace();
			GlState.restore();
		}
	}

	private static void init() {
		program = GlProgram.create("light_overlay", """
				#version 330 core
				layout(location = 0) in vec3 Position;
				layout(location = 1) in vec3 Shape;
				layout(location = 2) in vec4 Color;
				uniform mat4 ViewProj;
				uniform vec3 Offset;
				out vec3 shape;
				out vec4 color;
				void main() {
				    shape = Shape;
				    color = Color;
				    gl_Position = ViewProj * vec4(Position + Offset, 1.0);
				}
				""", """
				#version 330 core
				uniform int Linear;       // the shaders are on: the target holds light, not screen colours
				uniform sampler2D Table;  // see asShown() in sky.glsl
				in vec3 shape;
				in vec4 color;
				out vec4 fragColor;

				// how far a point is from the way between two others
				float way(vec2 p, vec2 a, vec2 b) {
				    vec2 d = b - a;
				    return length(p - a - d * clamp(dot(p - a, d) / dot(d, d), 0.0, 1.0));
				}

				void main() {
				    float a;
				    if (shape.z > 0.5) {
				        float d = abs(shape.y);
				        float s = max(fwidth(shape.y), 0.02);
				        a = 1.0 - smoothstep(1.0 - min(s, 0.9), 1.0, d);
				    } else {
				        // a cross with round ends and a little light around it
				        vec2 p = shape.xy;
				        float d = min(way(p, vec2(-0.45), vec2(0.45)), way(p, vec2(-0.45, 0.45), vec2(0.45, -0.45)));
				        float s = max(fwidth(d), 0.02);
				        a = 1.0 - smoothstep(0.085 - s, 0.085 + s, d);
				        a = max(a, 0.34 * exp(-d * 5.5) * (1.0 - smoothstep(0.7, 1.0, max(abs(p.x), abs(p.y)))));
				    }
				    a *= color.a;
				    if (a < 0.004) discard;
				    vec3 c = color.rgb;
				    if (Linear == 1) {
				        c = pow(c, vec3(2.2));
				        c = c / (1.0 - 0.88 * c) / texelFetch(Table, ivec2(8, 0), 0).r;
				    }
				    fragColor = vec4(c, a);
				}
				""");
		vao = GL30.glGenVertexArrays();
		vbo = GL15.glGenBuffers();
		fbo = GL30.glGenFramebuffers();
		send = true;
	}
}
