package dev.nitrogenium.render.post;

import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Light overlay: a cross on every block top where hostile mobs can spawn (block light 0 since
 * 1.18). Red: dark at any time. Yellow: lit only by the sky, so mobs spawn there at night.
 * The scan runs on the client tick every half second; drawing is one small raw-GL pass into the
 * world framebuffer with depth test, right after the world (before the hand), state saved and
 * restored like the built-in shaders.
 * <p>
 * Spawn spots are cached per 16x16x16 section and per block layer of it. A section is scanned again
 * only when it was rebuilt (blocks or light changed there or next to it: {@link #markSectionDirty},
 * called from the chunk upload) or after {@link #REFRESH_TICKS} as a safety net (sections that hold
 * only air are never rebuilt, and the light of their neighbours can still change). Walking around
 * only scans the layers that come into range, so standing or walking in a lit base costs next to
 * nothing instead of ~16 000 block checks twice a second. At most {@link #CELL_BUDGET} cells are
 * scanned per scan tick, nearest sections first.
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

	// ---------------------------------------------------------------- spawn spot cache
	/** A cached section is checked again after this many ticks even without a rebuild (10 s). */
	private static final int REFRESH_TICKS = 200;
	/** Block cells checked per scan tick at most (one section layer is 256). */
	private static final int CELL_BUDGET = 24_576;
	/** Cached sections are dropped once they are this many sections outside the scan window. */
	private static final int EVICT_MARGIN = 2;
	private static final Long2ObjectOpenHashMap<SectionSpots> CACHE = new Long2ObjectOpenHashMap<>();
	/** Sections rebuilt since their last scan (only keys present in {@link #CACHE}). */
	private static final LongOpenHashSet DIRTY = new LongOpenHashSet();
	private static int cacheWorld;
	private static long tickClock;
	// scan window of the last spot update and whether the drawn spots changed since
	private static int lastOriginX = Integer.MIN_VALUE, lastOriginY, lastOriginZ;
	private static boolean spotsChanged;
	private static boolean lastSpawn, lastChunks;
	// reused per scan: sections of the window, ordered nearest first
	private static final long[] ORDER_KEYS = new long[64];
	private static final int[] ORDER_DIST = new int[64];

	/** Spawn spots of one section: packed local x | y << 4 | z << 8 | yellow << 12. */
	private static final class SectionSpots {
		int[] spots = new int[16];
		int count;
		/** Bit per local block layer (0..15) that has been scanned. */
		int layers;
		long scannedAt;

		void add(int packed) {
			if (count == spots.length) spots = java.util.Arrays.copyOf(spots, count * 2);
			spots[count++] = packed;
		}

		/** Drops the spots of the given layers (bit mask), keeps the others. */
		void removeLayers(int mask) {
			int n = 0;
			for (int i = 0; i < count; i++) {
				int sp = spots[i];
				if ((mask & (1 << ((sp >> 4) & 15))) == 0) spots[n++] = sp;
			}
			count = n;
		}
	}

	private static long key(int sx, int sy, int sz) {
		return ((long) (sx & 0x3FFFFF) << 42) | ((long) (sz & 0x3FFFFF) << 20) | (sy & 0xFFFFF);
	}

	/**
	 * A chunk section was rebuilt (render thread, from the chunk upload): blocks or light changed in
	 * it. It and its neighbours are scanned again: a torch lights the sections around it, and the
	 * cell a mob would stand in can lie in the section above the ground it stands on.
	 */
	public static void markSectionDirty(long sectionPos) {
		if (CACHE.isEmpty()) return;
		int sx = SectionPos.x(sectionPos), sy = SectionPos.y(sectionPos), sz = SectionPos.z(sectionPos);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					long k = key(sx + dx, sy + dy, sz + dz);
					if (CACHE.containsKey(k)) DIRTY.add(k);
				}
			}
		}
	}

	private static void clearCache() {
		CACHE.clear();
		CACHE.trim();
		DIRTY.clear();
		DIRTY.trim();
		lastOriginX = Integer.MIN_VALUE; // the next scan rebuilds the geometry
	}

	private static GlProgram program;
	private static int vao, vbo, fbo;
	private static boolean broken;
	private static FloatBuffer staging;
	private static int stagingFloats;

	private LightOverlay() {
	}

	// ---------------------------------------------------------------- scan (client tick)

	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean spawn = cfg.lightOverlay, chunks = cfg.chunkBorders;
		if ((!spawn && !chunks) || client.level == null || client.player == null) {
			redVerts = yellowVerts = iceVerts = violetVerts = 0;
			if (!CACHE.isEmpty()) clearCache();
			lastOriginX = Integer.MIN_VALUE; // turned on again later: rebuild at once
			return;
		}
		tickClock++;
		if (++ticks % 10 != 0) return;
		ClientLevel world = client.level;
		int worldId = System.identityHashCode(world);
		if (worldId != cacheWorld) {
			clearCache();
			cacheWorld = worldId;
		}
		BlockPos center = client.player.blockPosition();
		int ox = center.getX(), oy = center.getY(), oz = center.getZ();
		boolean moved = ox != lastOriginX || oy != lastOriginY || oz != lastOriginZ;
		originX = ox;
		originY = oy;
		originZ = oz;
		boolean rebuild = moved || spawn != lastSpawn || chunks != lastChunks;
		if (spawn) {
			updateSpawnCache(world);
			rebuild |= spotsChanged;
		} else if (!CACHE.isEmpty()) {
			clearCache();
		}
		// nothing new (same block, same spots, same settings): the uploaded buffer stays as it is
		if (!rebuild) return;
		lastSpawn = spawn;
		lastChunks = chunks;
		lastOriginX = ox;
		lastOriginY = oy;
		lastOriginZ = oz;
		spotsChanged = false;
		RED.clear();
		YELLOW.clear();
		ICE.clear();
		VIOLET.clear();
		if (spawn) emitSpawns(RED, YELLOW);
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
		clearCache();
		cacheWorld = 0;
		RED.shrink();
		YELLOW.shrink();
		ICE.shrink();
		VIOLET.shrink();
		dirty = true;
	}

	/**
	 * Brings the cached spots of every section in the scan window up to date, nearest sections first,
	 * within {@link #CELL_BUDGET}. Sets {@link #spotsChanged} when any section was (re)scanned.
	 */
	private static void updateSpawnCache(ClientLevel world) {
		int minSx = (originX - RADIUS) >> 4, maxSx = (originX + RADIUS) >> 4;
		int minSz = (originZ - RADIUS) >> 4, maxSz = (originZ + RADIUS) >> 4;
		int minY = originY - DOWN, maxY = originY + UP;
		int minSy = minY >> 4, maxSy = maxY >> 4;
		int psx = originX >> 4, psy = originY >> 4, psz = originZ >> 4;

		// forget sections far outside the window (memory stays bounded however far the player walks)
		if (CACHE.size() > 48) {
			var it = CACHE.long2ObjectEntrySet().fastIterator();
			while (it.hasNext()) {
				long k = it.next().getLongKey();
				int sx = (int) (k >> 42), sz = (int) (k << 22 >> 42), sy = (int) (k << 44 >> 44);
				if (sx < minSx - EVICT_MARGIN || sx > maxSx + EVICT_MARGIN || sz < minSz - EVICT_MARGIN || sz > maxSz + EVICT_MARGIN
						|| sy < minSy - EVICT_MARGIN || sy > maxSy + EVICT_MARGIN) {
					it.remove();
					DIRTY.remove(k);
				}
			}
		}

		// window sections, nearest to the player's section first (insertion sort, at most 4 x 4 x 3)
		int n = 0;
		for (int sx = minSx; sx <= maxSx; sx++) {
			for (int sz = minSz; sz <= maxSz; sz++) {
				// skip columns the scan circle does not reach
				int nx = Math.max(sx * 16, Math.min(originX, sx * 16 + 15)) - originX;
				int nz = Math.max(sz * 16, Math.min(originZ, sz * 16 + 15)) - originZ;
				if (nx * nx + nz * nz > RADIUS * RADIUS) continue;
				for (int sy = minSy; sy <= maxSy && n < ORDER_KEYS.length; sy++) {
					int d = (sx - psx) * (sx - psx) + (sy - psy) * (sy - psy) + (sz - psz) * (sz - psz);
					int i = n++;
					while (i > 0 && ORDER_DIST[i - 1] > d) {
						ORDER_DIST[i] = ORDER_DIST[i - 1];
						ORDER_KEYS[i] = ORDER_KEYS[i - 1];
						i--;
					}
					ORDER_DIST[i] = d;
					ORDER_KEYS[i] = key(sx, sy, sz);
				}
			}
		}

		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), below = new BlockPos.MutableBlockPos();
		int budget = CELL_BUDGET;
		for (int i = 0; i < n && budget > 0; i++) {
			long k = ORDER_KEYS[i];
			int sx = (int) (k >> 42), sz = (int) (k << 22 >> 42), sy = (int) (k << 44 >> 44);
			int baseY = sy << 4;
			// layers of this section inside the vertical window
			int ly0 = Math.max(0, minY - baseY), ly1 = Math.min(15, maxY - baseY);
			if (ly0 > ly1) continue;
			int want = ((1 << (ly1 + 1)) - 1) & ~((1 << ly0) - 1);
			SectionSpots sec = CACHE.get(k);
			boolean stale = sec != null && (DIRTY.contains(k) || tickClock - sec.scannedAt > REFRESH_TICKS);
			int todo;
			if (sec == null) {
				sec = new SectionSpots();
				CACHE.put(k, sec);
				todo = want;
			} else if (stale) {
				todo = want;
			} else {
				todo = want & ~sec.layers;
			}
			if (todo == 0) continue;
			if (stale) {
				// the whole section is redone: layers outside the window are forgotten, not kept stale
				sec.removeLayers(0xFFFF);
				sec.layers = 0;
				DIRTY.remove(k);
				sec.scannedAt = tickClock;
			} else if (sec.layers == 0) {
				sec.scannedAt = tickClock;
			}
			for (int ly = 0; ly < 16; ly++) {
				if ((todo & (1 << ly)) == 0) continue;
				scanLayer(world, sec, sx << 4, baseY + ly, sz << 4, ly, pos, below);
				sec.layers |= 1 << ly;
				budget -= 256;
			}
			spotsChanged = true;
		}
	}

	/** One 16 x 16 block layer of a section: spots where a mob could spawn (cell empty, ground solid, dark). */
	private static void scanLayer(ClientLevel world, SectionSpots sec, int x0, int y, int z0, int ly,
			BlockPos.MutableBlockPos pos, BlockPos.MutableBlockPos below) {
		for (int lx = 0; lx < 16; lx++) {
			for (int lz = 0; lz < 16; lz++) {
				pos.set(x0 + lx, y, z0 + lz);
				BlockState at = world.getBlockState(pos);
				if (!at.getCollisionShape(world, pos).isEmpty() || !at.getFluidState().isEmpty()) continue;
				below.set(pos.getX(), y - 1, pos.getZ());
				BlockState ground = world.getBlockState(below);
				if (!ground.isFaceSturdy(world, below, Direction.UP)) continue;
				if (!ground.isValidSpawn(world, below, net.minecraft.world.entity.EntityTypes.ZOMBIE)) continue;
				if (world.getBrightness(LightLayer.BLOCK, pos) > 0) continue;
				boolean yellow = world.getBrightness(LightLayer.SKY, pos) > 0;
				sec.add(lx | ly << 4 | lz << 8 | (yellow ? 1 << 12 : 0));
			}
		}
	}

	/** Crosses for the cached spots inside the scan circle and height window around the player. */
	private static void emitSpawns(FloatList r, FloatList y) {
		int minY = originY - DOWN, maxY = originY + UP;
		var it = CACHE.long2ObjectEntrySet().fastIterator();
		while (it.hasNext()) {
			var e = it.next();
			long k = e.getLongKey();
			SectionSpots sec = e.getValue();
			int x0 = (int) (k >> 42) << 4, z0 = (int) (k << 22 >> 42) << 4, y0 = (int) (k << 44 >> 44) << 4;
			for (int i = 0; i < sec.count; i++) {
				int sp = sec.spots[i];
				int wy = y0 + ((sp >> 4) & 15);
				if (wy < minY || wy > maxY) continue;
				int dx = x0 + (sp & 15) - originX, dz = z0 + ((sp >> 8) & 15) - originZ;
				if (dx * dx + dz * dz > RADIUS * RADIUS) continue;
				cross((sp & (1 << 12)) != 0 ? y : r, dx, wy - originY, dz);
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
	public static void render(Minecraft client, Matrix4f[] matrices) {
		if (broken || !dev.nitrogenium.compat.GlContext.available() || redVerts + yellowVerts + iceVerts + violetVerts == 0) return;
		RenderTarget fb = client.gameRenderer.mainRenderTarget();
		if (fb.getColorTexture() == null || fb.getDepthTexture() == null) return;
		Matrix4f proj = null, viewRot = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (viewRot == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) viewRot = m;
		}
		if (proj == null) return;
		Matrix4f vp = VIEW_PROJ.set(proj);
		if (viewRot != null) vp.mul(viewRot);
		var cam = client.gameRenderer.mainCamera().position();
		GlState.save(1);
		try {
			if (program == null) init();
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, ((GlTexture) fb.getColorTexture()).glId(), 0);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, ((GlTexture) fb.getDepthTexture()).glId(), 0);
			if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
				throw new IllegalStateException("light overlay framebuffer incomplete");
			}
			GL11.glViewport(0, 0, fb.width, fb.height);
			GlState.markCapsChanged();
			GL11.glEnable(GL11.GL_DEPTH_TEST);
			GL11.glDepthFunc(dev.nitrogenium.compat.DepthConvention.NEARER_OR_EQUAL);
			GL20.glUseProgram(program.id);
			program.set("ViewProj", vp.get(VIEW_PROJ_ARRAY));
			program.set("Linear", dev.nitrogenium.render.light.Lighting.drawing() ? 1 : 0);
			program.set("Table", dev.nitrogenium.render.light.LightPasses.TABLE);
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
			dev.nitrogenium.core.Faults.report("light_overlay");
		} finally {
			GlState.restore();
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
				uniform int Linear;       // the shaders are on: the target holds light, not screen colours
				uniform sampler2D Table;  // see asShown() in sky.glsl
				out vec4 fragColor;
				void main() {
				    vec3 c = Color;
				    if (Linear == 1) {
				        c = pow(c, vec3(2.2));
				        c = c / (1.0 - 0.88 * c) / texelFetch(Table, ivec2(8, 0), 0).r;
				    }
				    fragColor = vec4(c, 1.0);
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
