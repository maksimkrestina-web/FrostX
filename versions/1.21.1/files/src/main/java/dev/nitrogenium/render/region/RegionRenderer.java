package dev.nitrogenium.render.region;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Collection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.system.MemoryUtil;

/**
 * Region renderer for Minecraft 1.21.1.
 * <p>
 * Vanilla gives every section layer its own vertex buffer and vertex array, so each costs a chunk offset
 * upload, a vertex array switch and a draw call; through GLES translators these dominate the frame. Here the
 * opaque and cutout meshes of 8×4×8 sections share one buffer per layer, vertex positions are relative to the
 * region, and sections next to each other in the buffer are drawn with one call. The layer's render state and
 * shader, the visibility graph and the translucent layer stay vanilla's. Uploads run through vanilla's queue
 * (and the frame budget on it), so there is no queue here.
 */
public final class RegionRenderer {
	static final int ARENA_LAYERS = 3;

	private static final Long2ObjectOpenHashMap<Region> REGIONS = new Long2ObjectOpenHashMap<>();
	private static final ArrayList<Region> REGION_LIST = new ArrayList<>();
	/** Arenas with draws in the layer being drawn. */
	private static final ArrayList<RegionArena> VISIBLE = new ArrayList<>();
	private static final ArrayList<RegionArena> MAINTENANCE = new ArrayList<>();
	/** Arenas with freed ranges that still hold old geometry (zeroed a little every frame). */
	private static final ArrayList<RegionArena> ZERO_QUEUE = new ArrayList<>();
	private static final long ZERO_BYTES_PER_FRAME = 1L << 20;
	/** A section that reports a layer as empty this many frames in a row gives its old geometry back. */
	private static final int EMPTY_PASSES = 120;
	private static ByteBuffer zeros;

	private static volatile boolean failed;
	private static volatile boolean reloadRequested;
	private static int capable = -1;
	/** Counts drawn layers: a draw list belongs to one of them. */
	private static int pass;
	private static int quadIndices, quadIndexCapacity;

	static int repacks;
	private static int draws, lastDraws, sections, lastSections;

	private RegionRenderer() {
	}

	/** Whether new section meshes should go into region arenas. */
	public static boolean enabled() {
		return !failed && capable == 1 && dev.nitrogenium.compat.Compat.ownTerrain()
				&& NitrogeniumConfig.get().drawBackend != NitrogeniumConfig.DrawBackend.VANILLA;
	}

	static final RenderType[] LAYERS = {RenderType.solid(), RenderType.cutoutMipped(), RenderType.cutout()};

	public static RenderType arenaLayer(int i) {
		return LAYERS[i];
	}

	public static int arenaIndex(RenderType layer) {
		if (layer == RenderType.solid()) return 0;
		if (layer == RenderType.cutoutMipped()) return 1;
		if (layer == RenderType.cutout()) return 2;
		return -1;
	}

	// ------------------------------------------------------------------ build / upload

	/** Build worker, right after a section layer was meshed: store positions relative to the region. */
	public static void prepareOnWorker(RenderType layer, MeshData built, long section) {
		if (arenaIndex(layer) < 0 || !enabled() || built.indexBuffer() != null) return;
		MeshData.DrawState state = built.drawState();
		if (state.mode() != VertexFormat.Mode.QUADS || state.format() != DefaultVertexFormat.BLOCK
				|| VertexFormatElement.POSITION.type() != VertexFormatElement.Type.FLOAT) return;
		int vertices = state.vertexCount();
		ByteBuffer data = built.vertexBuffer();
		if (vertices < 4 || (vertices & 3) != 0 || data.isReadOnly() || data.remaining() != vertices * state.format().getVertexSize()) return;
		shift(built, section, 1);
		((FaceRangeHolder) (Object) built).nitrogenium$setRegionShifted(true, section, arenaIndex(layer));
	}

	private static void shift(MeshData built, long section, int sign) {
		float dx = (SectionPos.x(section) & 7) * 16 * sign, dy = (SectionPos.y(section) & 3) * 16 * sign, dz = (SectionPos.z(section) & 7) * 16 * sign;
		if (dx == 0 && dy == 0 && dz == 0) return;
		VertexFormat format = built.drawState().format();
		int stride = format.getVertexSize(), vertices = built.drawState().vertexCount();
		long p = MemoryUtil.memAddress(built.vertexBuffer()) + format.getOffset(VertexFormatElement.POSITION);
		for (int v = 0; v < vertices; v++, p += stride) {
			MemoryUtil.memPutFloat(p, MemoryUtil.memGetFloat(p) + dx);
			MemoryUtil.memPutFloat(p + 4, MemoryUtil.memGetFloat(p + 4) + dy);
			MemoryUtil.memPutFloat(p + 8, MemoryUtil.memGetFloat(p + 8) + dz);
		}
	}

	/** Where the section's previous mesh lies, if the new one goes to the same arena: it is offered that place first. */
	public static int hint(ArenaSlice old, MeshData mesh) {
		FaceRangeHolder holder = (FaceRangeHolder) (Object) mesh;
		return !old.isClosed() && holder.nitrogenium$isRegionShifted() && holder.nitrogenium$getRegionSection() == old.sectionPos ? old.offset : -1;
	}

	/** Render thread: stores the mesh in its region. Null if it has to take vanilla's path after all (positions are restored then). */
	public static ArenaSlice upload(MeshData mesh, int hint) {
		FaceRangeHolder holder = (FaceRangeHolder) (Object) mesh;
		long pos = holder.nitrogenium$getRegionSection();
		int li = holder.nitrogenium$getArenaLayer();
		if (enabled() && li >= 0) {
			try {
				int sx = SectionPos.x(pos), sy = SectionPos.y(pos), sz = SectionPos.z(pos);
				long key = Region.key(sx >> 3, sy >> 2, sz >> 3);
				Region region = REGIONS.get(key);
				if (region == null) {
					region = new Region(key, sx >> 3, sy >> 2, sz >> 3);
					REGIONS.put(key, region);
					REGION_LIST.add(region);
				}
				RegionArena arena = region.arenas[li];
				if (arena == null) arena = region.arenas[li] = new RegionArena(region, li, mesh.drawState().format().getVertexSize());
				int local = ((sy & 3) * 8 + (sz & 7)) * 8 + (sx & 7);
				ArenaSlice slice = arena.allocate(pos, local, mesh.drawState().vertexCount() / 4, holder.nitrogenium$getFaceRanges(), hint);
				arena.write(slice, mesh.vertexBuffer());
				SunShadows.terrainChanged(pos);
				GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
				return slice;
			} catch (Throwable t) {
				fail("upload", t);
			}
		}
		shift(mesh, pos, -1);
		holder.nitrogenium$setRegionShifted(false, 0, -1);
		return null;
	}

	public static void dropSlices(Collection<VertexBuffer> buffers) {
		if (!RenderSystem.isOnRenderThread()) return;
		for (VertexBuffer b : buffers) ((ArenaHolder) b).nitrogenium$dropSlice();
	}

	static int regionListSize() {
		return REGION_LIST.size();
	}

	static Region regionAt(int i) {
		return REGION_LIST.get(i);
	}

	// ------------------------------------------------------------------ arena upkeep

	static void release(ArenaSlice slice) {
		if (!RenderSystem.isOnRenderThread()) {
			Minecraft.getInstance().execute(() -> release(slice));
			return;
		}
		RegionArena arena = slice.arena;
		arena.free(slice);
		SunShadows.terrainChanged(slice.sectionPos);
		// an arena of a world that was left: its buffer is already gone, nothing to queue
		if (arena.region.dead) return;
		if (!arena.pendingMaintenance) {
			arena.pendingMaintenance = true;
			MAINTENANCE.add(arena);
		}
		if (arena.hasStale() && !arena.pendingZero) {
			arena.pendingZero = true;
			ZERO_QUEUE.add(arena);
		}
	}

	/**
	 * Once per frame: release emptied arenas and shrink mostly empty ones (a few per frame), and
	 * overwrite up to {@link #ZERO_BYTES_PER_FRAME} of freed space with zeros so draws can run across it.
	 */
	private static void maintain() {
		for (int n = 0; n < 8 && !MAINTENANCE.isEmpty(); n++) {
			RegionArena arena = MAINTENANCE.remove(MAINTENANCE.size() - 1);
			arena.pendingMaintenance = false;
			Region region = arena.region;
			if (region.dead || region.arenas[arena.layerIndex] != arena) continue;
			if (arena.maintain()) {
				region.arenas[arena.layerIndex] = null;
				if (region.isEmpty() && REGIONS.get(region.key) == region) {
					REGIONS.remove(region.key);
					REGION_LIST.remove(region);
				}
			}
		}
		if (!ZERO_QUEUE.isEmpty()) {
			if (zeros == null) zeros = ByteBuffer.allocateDirect(64 * 1024).order(ByteOrder.nativeOrder());
			long budget = ZERO_BYTES_PER_FRAME;
			while (budget > 0 && !ZERO_QUEUE.isEmpty()) {
				RegionArena arena = ZERO_QUEUE.get(ZERO_QUEUE.size() - 1);
				if (!arena.region.dead && arena.buffer != 0) budget -= arena.zeroStale(zeros, budget);
				if (arena.region.dead || arena.buffer == 0 || !arena.hasStale()) {
					arena.pendingZero = false;
					ZERO_QUEUE.remove(ZERO_QUEUE.size() - 1);
				}
			}
		}
		GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
	}

	/** Client thread, after a disconnect: buffers of sections the game never closed are freed now. */
	public static void onWorldLeave() {
		// runs a little after the disconnect; if a new world is already there, its arenas are in use
		if (Minecraft.getInstance().level != null) return;
		for (int i = 0, n = REGION_LIST.size(); i < n; i++) {
			Region r = REGION_LIST.get(i);
			r.dead = true;
			for (RegionArena a : r.arenas) if (a != null) a.close();
		}
		REGIONS.clear();
		REGION_LIST.clear();
		MAINTENANCE.clear();
		ZERO_QUEUE.clear();
		VISIBLE.clear();
	}

	/** Start of every client frame. */
	public static void onFrameStart(Minecraft client) {
		if (capable < 0) {
			var caps = GL.getCapabilities();
			// growing an arena copies it on the GPU; GL4ES on OpenGL ES 2 has no such copy
			capable = (caps.OpenGL31 || caps.GL_ARB_copy_buffer) && caps.glCopyBufferSubData != 0L ? 1 : 0;
			if (capable == 0) Nitrogenium.LOGGER.info("[Nitrogenium] No buffer copies on this driver: terrain stays on vanilla's path");
		}
		if (!MAINTENANCE.isEmpty() || !ZERO_QUEUE.isEmpty()) {
			try {
				maintain();
			} catch (Throwable t) {
				fail("maintenance", t);
			}
		}
		if (reloadRequested) {
			reloadRequested = false;
			if (client.levelRenderer != null && client.level != null) client.levelRenderer.allChanged();
		}
	}

	/** Option changes that affect meshes (leaves, culling, renderer) rebuild the terrain, on the render thread. */
	public static void requestReload() {
		reloadRequested = true;
	}

	// ------------------------------------------------------------------ drawing

	/** Start of the frame's terrain pass. */
	public static void beginFrame() {
		lastDraws = draws;
		lastSections = sections;
		draws = sections = 0;
		VISIBLE.clear();
		pass++;
	}

	/**
	 * A visible section in a layer the arenas hold. Its geometry is noted for {@link #drawLayer}; true if the
	 * section has to be drawn the game's way instead.
	 */
	static boolean visit(SectionRenderDispatcher.RenderSection section, RenderType layer, int index) {
		boolean empty = section.getCompiled().isEmpty(layer);
		VertexBuffer buffer = ((ArenaSection) section).nitrogenium$arenaBuffer(index);
		ArenaHolder holder = (ArenaHolder) buffer;
		ArenaSlice slice = holder.nitrogenium$getSlice();
		if (slice == null) return !empty;
		collect(buffer, holder, slice, empty);
		return false;
	}

	private static void collect(VertexBuffer buffer, ArenaHolder holder, ArenaSlice slice, boolean empty) {
		if (empty) {
			// normal for a moment between an upload and the switch to the new mesh; for good, it is a layer
			// the section no longer has
			if (++slice.emptyPasses > EMPTY_PASSES) holder.nitrogenium$dropSlice();
			return;
		}
		slice.emptyPasses = 0;
		if (slice.isClosed() || slice.arena.region.dead) return;
		int vs = 0, ve = slice.quads;
		FaceRanges ranges = slice.ranges;
		if (ranges != null && ranges.totalQuads == slice.quads) {
			long span = FaceCulling.visibleSpan(ranges);
			if (span < 0) return; // every face points away from the camera
			vs = (int) (span >>> 32);
			ve = (int) span;
		}
		AnimationVisibility.markDrawn(((FaceRangeCarrier) buffer).nitrogenium$getAnimMask());
		Region.DrawList dl = slice.arena.draws;
		if (dl.frame != pass) {
			dl.frame = pass;
			dl.size = 0;
			VISIBLE.add(slice.arena);
		}
		dl.add(slice.offset, slice.offset + slice.quads, slice.offset + vs, slice.offset + ve, 0);
		sections++;
	}

	/** After vanilla's section loop, with the layer's render state and shader applied: the visible regions. */
	public static void drawLayer(RenderType layer, double camX, double camY, double camZ) {
		if (VISIBLE.isEmpty()) return;
		ShaderInstance shader = RenderSystem.getShader();
		Uniform offset = shader == null ? null : shader.CHUNK_OFFSET;
		if (offset != null) {
			try {
				BufferUploader.invalidate();
				for (int i = 0, n = VISIBLE.size(); i < n; i++) {
					RegionArena arena = VISIBLE.get(i);
					Region.DrawList dl = arena.draws;
					if (arena.buffer == 0 || arena.region.dead || dl.size == 0) continue;
					dl.sort();
					bind(arena, dl.sliceEnd[dl.size - 1]);
					Region r = arena.region;
					offset.set((float) (r.originX - camX), (float) (r.originY - camY), (float) (r.originZ - camZ));
					offset.upload();
					int runStart = dl.visStart[0], runEnd = dl.visEnd[0], runSliceEnd = dl.sliceEnd[0];
					for (int k = 1; k <= dl.size; k++) {
						// neighbours in the buffer, or separated only by freed space that holds zeros; the skipped
						// faces in between face away from the camera and the GPU drops them (these layers cull)
						if (k < dl.size && (dl.sliceStart[k] == runSliceEnd || arena.gapIsEmpty(runSliceEnd, dl.sliceStart[k]))) {
							runEnd = dl.visEnd[k];
							runSliceEnd = dl.sliceEnd[k];
							continue;
						}
						GlStateManager._drawElements(GL11.GL_TRIANGLES, (runEnd - runStart) * 6, GL11.GL_UNSIGNED_INT, (long) runStart * 24L);
						draws++;
						if (k < dl.size) {
							runStart = dl.visStart[k];
							runEnd = dl.visEnd[k];
							runSliceEnd = dl.sliceEnd[k];
						}
					}
				}
				offset.set(0f, 0f, 0f);
			} catch (Throwable t) {
				fail("draw", t);
			}
		}
		VISIBLE.clear();
		pass++;
	}

	/** Binds the arena's vertex array and makes sure the quad index buffer reaches {@code quads}. */
	private static void bind(RegionArena arena, int quads) {
		if (arena.vao == 0) {
			arena.vao = GlStateManager._glGenVertexArrays();
			GlStateManager._glBindVertexArray(arena.vao);
			GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, arena.buffer);
			DefaultVertexFormat.BLOCK.setupBufferState();
			if (quadIndices == 0) quadIndices = GlStateManager._glGenBuffers();
			GlStateManager._glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, quadIndices);
			GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
		} else {
			GlStateManager._glBindVertexArray(arena.vao);
		}
		if (quads <= quadIndexCapacity) return;
		// the index buffer is the same for every arena: 0 1 2 2 3 0, 4 5 6 6 7 4...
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

	private static void fail(String where, Throwable t) {
		if (failed) return;
		failed = true;
		dev.nitrogenium.core.Faults.report("regions");
		reloadRequested = true;
		Nitrogenium.LOGGER.error("[Nitrogenium] Region renderer disabled after an error in {}; falling back to vanilla terrain", where, t);
	}

	// ------------------------------------------------------------------ statistics

	public static void countDraws(int n) {
		draws += n;
	}

	public static int lastDrawCalls() {
		return lastDraws;
	}

	public static int lastSectionsBatched() {
		return lastSections;
	}

	public static int regionCount() {
		return REGIONS.size();
	}

	public static int repackCount() {
		return repacks;
	}

	public static long arenaBytes() {
		long b = 0;
		for (Region r : REGION_LIST) {
			for (RegionArena a : r.arenas) if (a != null) b += a.bytes();
		}
		return b;
	}
}
