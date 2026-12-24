package dev.nitrogenium.render.region;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicUniforms;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryUtil;

/**
 * Region renderer: fewer terrain draw calls, built on Minecraft's own GPU API.
 * <p>
 * Since 26.1 vanilla keeps all sections in a few large buffers, but every section layer still costs a
 * uniform block binding and a draw call; through GLES translators these dominate the frame. Here the opaque
 * and cutout meshes of 8×4×8 sections share one buffer per layer, vertex positions are relative to the
 * region, the whole region uses ONE uniform block, and sections next to each other in the buffer are drawn
 * with a single call. Vanilla's shaders, pipelines, visibility graph, render passes and translucent layer are
 * used unchanged: the regions are added to vanilla's draw list as a few larger draws.
 * <p>
 * Life of a mesh: the build worker shifts the positions ({@link #prepareOnWorker}) and queues a copy
 * ({@link #stage}); the render thread copies it into the region's buffer ({@link #drain}) once the whole
 * section is complete, shows the new mesh and drops the old one in the same step.
 */
public final class RegionRenderer {
	static final int ARENA_LAYERS = 2;
	private static final ChunkSectionLayer[] LAYERS = {ChunkSectionLayer.SOLID, ChunkSectionLayer.CUTOUT};

	/** What {@link #stage} did with a mesh layer. */
	public static final int NOT_MINE = 0, QUEUED = 1, FULL = 2;

	private static final Long2ObjectOpenHashMap<Region> REGIONS = new Long2ObjectOpenHashMap<>();
	private static final ArrayList<Region> REGION_LIST = new ArrayList<>();
	/** Arenas with draws this frame, per layer. */
	@SuppressWarnings("unchecked")
	private static final ArrayList<RegionArena>[] VISIBLE = new ArrayList[]{new ArrayList<>(), new ArrayList<>()};
	private static final ArrayList<RegionArena> MAINTENANCE = new ArrayList<>();
	/** Arenas with freed ranges that still hold old geometry (zeroed a little every frame). */
	private static final ArrayList<RegionArena> ZERO_QUEUE = new ArrayList<>();
	private static final long ZERO_BYTES_PER_FRAME = 1L << 20;
	private static ByteBuffer zeros;

	private static volatile boolean failed;
	private static volatile boolean reloadRequested;
	private static int frame;
	private static int arenaDraws, arenaSections, maxIndices;

	static int repacks;
	private static int drawCalls, sections;

	private RegionRenderer() {
	}

	/** Whether new section meshes should go into region arenas. */
	public static boolean enabled() {
		if (failed || !dev.nitrogenium.compat.Compat.ownTerrain()
				|| NitrogeniumConfig.get().drawBackend == NitrogeniumConfig.DrawBackend.VANILLA) return false;
		return true;
	}

	static int arenaIndex(ChunkSectionLayer layer) {
		if (layer == ChunkSectionLayer.SOLID) return 0;
		if (layer == ChunkSectionLayer.CUTOUT) return 1;
		return -1;
	}

	// ------------------------------------------------------------------ build worker

	/** Right after a section layer was meshed: store positions relative to the region. */
	public static void prepareOnWorker(ChunkSectionLayer layer, MeshData built, int sectionX, int sectionY, int sectionZ) {
		if (arenaIndex(layer) < 0 || !enabled() || built.indexBuffer() != null) return;
		int position = positionOffset(built);
		int stride = built.drawState().format().getVertexSize(), vertices = built.drawState().vertexCount();
		if (position < 0 || vertices < 4 || (vertices & 3) != 0) return;
		ByteBuffer data = built.vertexBuffer();
		if (data.isReadOnly() || data.remaining() != vertices * stride) return;
		shift(data, stride, position, vertices, (sectionX & 7) * 16, (sectionY & 3) * 16, (sectionZ & 7) * 16);
		((FaceRangeHolder) (Object) built).nitrogenium$setRegionShifted(true);
	}

	/** Byte offset of the float position in a quad mesh, or -1 if the layout is not the expected one. */
	private static int positionOffset(MeshData built) {
		VertexFormat format = built.drawState().format();
		int at = format.contains(VertexFormatElement.POSITION) && VertexFormatElement.POSITION.type() == VertexFormatElement.Type.FLOAT ? format.getOffset(VertexFormatElement.POSITION) : -1;
		if (at < 0 || !(built.drawState().mode() == VertexFormat.Mode.QUADS)) return -1;
		return at;
	}

	private static void shift(ByteBuffer data, int stride, int position, int vertices, int dx, int dy, int dz) {
		if ((dx | dy | dz) == 0) return;
		long p = MemoryUtil.memAddress(data) + position;
		for (int v = 0; v < vertices; v++, p += stride) {
			MemoryUtil.memPutFloat(p, MemoryUtil.memGetFloat(p) + dx);
			MemoryUtil.memPutFloat(p + 4, MemoryUtil.memGetFloat(p + 4) + dy);
			MemoryUtil.memPutFloat(p + 8, MemoryUtil.memGetFloat(p + 8) + dz);
		}
	}

	// ------------------------------------------------------------------ upload queue

	/** A finished section mesh on its way to the GPU: copies of its arena layers. */
	private static final class Pending {
		final SectionRenderDispatcher.RenderSection section;
		final CompiledSectionMesh mesh;
		final long node;
		final int expected;
		final ByteBuffer[] data = new ByteBuffer[ARENA_LAYERS];
		int got;
		boolean dead;

		Pending(SectionRenderDispatcher.RenderSection section, CompiledSectionMesh mesh) {
			this.section = section;
			this.mesh = mesh;
			this.node = section.getSectionNode();
			int n = 0;
			for (ChunkSectionLayer layer : LAYERS) if (shifted(mesh, layer)) n++;
			this.expected = n;
		}
	}

	private static final Object LOCK = new Object();
	private static final IdentityHashMap<CompiledSectionMesh, Pending> PENDING = new IdentityHashMap<>();
	private static ArrayList<Pending> queue = new ArrayList<>(), spare = new ArrayList<>();
	private static long pendingBytes;
	/** Mesh copies waiting for the render thread; build workers wait above this, as they do for vanilla's staging buffer. */
	private static final long MAX_PENDING_BYTES = 32L << 20;
	/** Sections this close to the camera (blocks, squared) are uploaded regardless of the frame's budget. */
	private static final double NEAR_SQ = 28 * 28;

	private static boolean shifted(CompiledSectionMesh mesh, ChunkSectionLayer layer) {
		SectionMesh.SectionDraw draw = mesh.getSectionDraw(layer);
		return draw != null && ((FaceRangeHolder) (Object) draw).nitrogenium$isRegionShifted();
	}

	/** Any thread: takes over the upload of a region-relative layer. */
	public static int stage(SectionRenderDispatcher.RenderSection section, CompiledSectionMesh mesh, ChunkSectionLayer layer,
			ByteBuffer vertices, boolean renderThread) {
		int li = arenaIndex(layer);
		if (li < 0 || vertices == null || !shifted(mesh, layer)) return NOT_MINE;
		synchronized (LOCK) {
			if (!renderThread && pendingBytes > MAX_PENDING_BYTES) return FULL;
			Pending p = PENDING.get(mesh);
			if (p == null) {
				p = new Pending(section, mesh);
				PENDING.put(mesh, p);
				queue.add(p);
			}
			if (p.data[li] == null) {
				ByteBuffer copy = MemoryUtil.memAlloc(vertices.remaining());
				MemoryUtil.memCopy(vertices, copy);
				p.data[li] = copy;
				p.got++;
				pendingBytes += copy.remaining();
			}
		}
		return QUEUED;
	}

	/** Any thread: the mesh is thrown away (section unloaded, build cancelled, or replaced by a newer mesh). */
	public static void releaseMesh(SectionMesh mesh) {
		if (!(mesh instanceof CompiledSectionMesh compiled)) return;
		synchronized (LOCK) {
			Pending p = PENDING.remove(compiled);
			if (p != null) {
				p.dead = true;
				free(p);
			}
		}
		for (ChunkSectionLayer layer : LAYERS) {
			SectionMesh.SectionDraw draw = compiled.getSectionDraw(layer);
			ArenaSlice slice = draw == null ? null : ((ArenaHolder) (Object) draw).nitrogenium$getSlice();
			if (slice != null) slice.close();
		}
	}

	private static void free(Pending p) {
		for (int i = 0; i < ARENA_LAYERS; i++) {
			if (p.data[i] == null) continue;
			pendingBytes -= p.data[i].capacity();
			MemoryUtil.memFree(p.data[i]);
			p.data[i] = null;
		}
	}

	/** Render thread, after vanilla uploaded its own part: complete sections move to their region buffers. */
	public static void drain() {
		ArrayList<Pending> work;
		synchronized (LOCK) {
			if (queue.isEmpty()) return;
			work = queue;
			queue = spare;
			spare = work;
		}
		ChunkStreaming.beginFrame();
		var camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		int n = work.size();
		for (int i = 0; i < n; i++) {
			Pending p = work.get(i);
			if (p.dead) continue;
			boolean ready = complete(p);
			if (ready) {
				double dx = SectionPos.sectionToBlockCoord(SectionPos.x(p.node), 8) - camera.x;
				double dy = SectionPos.sectionToBlockCoord(SectionPos.y(p.node), 8) - camera.y;
				double dz = SectionPos.sectionToBlockCoord(SectionPos.z(p.node), 8) - camera.z;
				ready = dx * dx + dy * dy + dz * dz < NEAR_SQ || ChunkStreaming.mayUploadMore(n - i);
			}
			if (!ready) {
				synchronized (LOCK) {
					if (!p.dead) queue.add(p);
				}
				continue;
			}
			upload(p);
		}
		work.clear();
	}

	/** All layers of the mesh are here: the arena layers in the queue, the others in vanilla's buffers. */
	private static boolean complete(Pending p) {
		synchronized (LOCK) {
			if (p.dead || p.got < p.expected) return false;
		}
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
			if (p.mesh.getSectionDraw(layer) == null || shifted(p.mesh, layer)) continue;
			if (!p.mesh.isVertexBufferUploaded(layer) || !p.mesh.isIndexBufferUploaded(layer)) return false;
		}
		return true;
	}

	private static void upload(Pending p) {
		SectionUpload section = (SectionUpload) p.section;
		if (failed || p.section.getSectionNode() != p.node) {
			// the section was moved to another place (or the arenas are off) while this mesh was on its way
			section.nitrogenium$releaseSectionMesh(p.mesh);
			return;
		}
		try {
			SectionMesh before = p.section.getSectionMesh();
			int sx = SectionPos.x(p.node), sy = SectionPos.y(p.node), sz = SectionPos.z(p.node);
			long key = Region.key(sx >> 3, sy >> 2, sz >> 3);
			Region region = REGIONS.get(key);
			if (region == null) {
				region = new Region(key, sx >> 3, sy >> 2, sz >> 3);
				REGIONS.put(key, region);
				REGION_LIST.add(region);
			}
			int local = ((sy & 3) * 8 + (sz & 7)) * 8 + (sx & 7);
			for (int li = 0; li < ARENA_LAYERS; li++) {
				ByteBuffer data = p.data[li];
				if (data == null) continue;
				ChunkSectionLayer layer = LAYERS[li];
				SectionMesh.SectionDraw draw = p.mesh.getSectionDraw(layer);
				int quads = draw.indexCount() / 6;
				RegionArena arena = region.arenas[li];
				if (arena == null) {
					VertexFormat format = layer.vertexFormat();
					arena = new RegionArena(region, li, data.remaining() / (quads * 4));
					arena.positionOffset = format.getOffset(VertexFormatElement.POSITION);
					arena.uvOffset = format.contains(VertexFormatElement.UV0) ? format.getOffset(VertexFormatElement.UV0) : -1;
					arena.colorOffset = format.contains(VertexFormatElement.COLOR) ? format.getOffset(VertexFormatElement.COLOR) : -1;
					region.arenas[li] = arena;
				}
				if (data.remaining() != quads * arena.quadBytes) throw new IllegalStateException("terrain vertex size changed");
				// the previous mesh of this section goes first, its place is offered to the new one; nothing is
				// drawn between here and the switch to the new mesh below
				int hint = -1;
				SectionMesh.SectionDraw old = before == null ? null : before.getSectionDraw(layer);
				ArenaSlice oldSlice = old == null ? null : ((ArenaHolder) (Object) old).nitrogenium$getSlice();
				if (oldSlice != null && !oldSlice.isClosed()) {
					if (oldSlice.arena == arena) hint = oldSlice.offset;
					oldSlice.close();
				}
				ArenaSlice slice = arena.allocate(p.node, local, quads, ((FaceRangeHolder) (Object) draw).nitrogenium$getFaceRanges(), hint);
				((ArenaHolder) (Object) draw).nitrogenium$setSlice(slice);
				arena.write(slice, data);
				slice.animMask = ((FaceRangeHolder) (Object) draw).nitrogenium$getAnimMask();
				((ArenaMesh) p.mesh).nitrogenium$setArenaSlice(li, slice);
				p.mesh.setVertexBufferUploaded(layer);
				p.mesh.setIndexBufferUploaded(layer);
			}
			synchronized (LOCK) {
				PENDING.remove(p.mesh);
				p.dead = true;
				free(p);
			}
			section.nitrogenium$checkSectionMesh(p.mesh);
		} catch (Throwable t) {
			fail("upload", t);
			section.nitrogenium$releaseSectionMesh(p.mesh);
		}
	}

	/** The section dispatcher is going away: nothing queued will be shown any more. */
	public static void clearQueue() {
		synchronized (LOCK) {
			for (Pending p : PENDING.values()) {
				p.dead = true;
				free(p);
			}
			PENDING.clear();
			queue.clear();
		}
	}

	// ------------------------------------------------------------------ arena upkeep

	static void release(ArenaSlice slice) {
		Minecraft client = Minecraft.getInstance();
		if (!client.isSameThread()) {
			client.execute(() -> release(slice));
			return;
		}
		RegionArena arena = slice.arena;
		arena.free(slice);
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
				if (!arena.region.dead && arena.buffer != null) budget -= arena.zeroStale(zeros, budget);
				if (arena.region.dead || arena.buffer == null || !arena.hasStale()) {
					arena.pendingZero = false;
					ZERO_QUEUE.remove(ZERO_QUEUE.size() - 1);
				}
			}
		}
	}

	/** Client thread, after a disconnect: buffers of sections the game never closed are freed now. */
	public static void onWorldLeave() {
		drawCalls = sections = 0;
		// runs a little after the disconnect; if a new world is already there, its arenas are in use
		if (Minecraft.getInstance().level != null) return;
		clearQueue();
		for (int i = 0, n = REGION_LIST.size(); i < n; i++) {
			Region r = REGION_LIST.get(i);
			r.dead = true;
			for (RegionArena a : r.arenas) if (a != null) a.close();
		}
		REGIONS.clear();
		REGION_LIST.clear();
		MAINTENANCE.clear();
		ZERO_QUEUE.clear();
		VISIBLE[0].clear();
		VISIBLE[1].clear();
	}

	/** Start of every client frame (outside any render pass). */
	public static void onFrameStart(Minecraft client) {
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

	/** Rebuild all sections with the current settings, on the render thread. */
	public static void requestReload() {
		reloadRequested = true;
	}

	// ------------------------------------------------------------------ draw list

	/** Start of the terrain draw list. */
	public static void beginFrame() {
		frame++;
		arenaDraws = arenaSections = maxIndices = 0;
		VISIBLE[0].clear();
		VISIBLE[1].clear();
	}

	/**
	 * A visible section: its arena layers are noted for the draw list. True if it also has layers the game's
	 * own loop has to draw.
	 */
	static boolean visit(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection section, long now) {
		if (!(section.getSectionMesh() instanceof ArenaMesh mesh)) return true;
		ArenaSlice[] slices = mesh.nitrogenium$arenaSlices();
		if (slices != null) {
			float visibility = section.getVisibility(now);
			for (ArenaSlice slice : slices) if (slice != null) collect(slice, visibility);
		}
		return mesh.nitrogenium$hasOtherLayers();
	}

	private static void collect(ArenaSlice slice, float visibility) {
		if (slice.isClosed() || slice.arena.region.dead) return;
		int vs = 0, ve = slice.quads;
		FaceRanges ranges = slice.ranges;
		if (ranges != null && ranges.totalQuads == slice.quads) {
			long span = FaceCulling.visibleSpan(ranges);
			if (span < 0) return; // every face points away from the camera
			vs = (int) (span >>> 32);
			ve = (int) span;
		}
		AnimationVisibility.markDrawn(slice.animMask);
		RegionArena arena = slice.arena;
		Region.DrawList dl = arena.draws;
		if (dl.frame != frame) {
			dl.frame = frame;
			dl.size = 0;
			VISIBLE[arena.layerIndex].add(arena);
		}
		// fully visible sections share the region's uniform block; fading ones need their own (negative: percent)
		int uniform = visibility >= 1f ? 1 : -1 - Float.floatToIntBits(Math.max(0f, visibility));
		dl.add(slice.offset, slice.offset + slice.quads, slice.offset + vs, slice.offset + ve, uniform);
		arenaSections++;
	}

	@SuppressWarnings("unchecked")
	private static BiConsumer<GpuBufferSlice[], RenderPass.UniformUploader>[] consumers = new BiConsumer[256];

	/** Adds the visible regions to vanilla's draw list: uniform blocks to {@code infos}, draws to one group per layer. */
	public static void emit(List<DynamicUniforms.ChunkSectionInfo> infos,
			EnumMap<ChunkSectionLayer, Int2ObjectOpenHashMap<List<RenderPass.Draw<GpuBufferSlice[]>>>> groups, Matrix4fc modelView) {
		if (arenaSections == 0) return;
		var atlas = Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
		int width = atlas.getWidth(0), height = atlas.getHeight(0);
		Matrix4f matrix = new Matrix4f(modelView);
		for (int li = 0; li < ARENA_LAYERS; li++) {
			ArrayList<RegionArena> visible = VISIBLE[li];
			if (visible.isEmpty()) continue;
			ArrayList<RenderPass.Draw<GpuBufferSlice[]>> draws = new ArrayList<>();
			for (int a = 0, n = visible.size(); a < n; a++) {
				RegionArena arena = visible.get(a);
				Region region = arena.region;
				if (arena.buffer == null || arena.draws.size == 0) continue;
				merge(arena, (first, quads, uniform) -> {
					int index;
					if (uniform > 0) {
						if (region.uniformFrame != frame) {
							region.uniformFrame = frame;
							region.uniformIndex = infos.size();
							infos.add(new DynamicUniforms.ChunkSectionInfo(matrix, region.originX, region.originY, region.originZ, 1f, width, height));
						}
						index = region.uniformIndex;
					} else {
						index = infos.size();
						infos.add(new DynamicUniforms.ChunkSectionInfo(matrix, region.originX, region.originY, region.originZ, visibility(uniform), width, height));
					}
					draws.add(new RenderPass.Draw<>(0, arena.buffer, null, null, 0, quads * 6, first * 4, consumer(index)));
				});
			}
			if (!draws.isEmpty()) groups.get(LAYERS[li]).put(0x4E54524F + li, draws);
		}
	}

	private static BiConsumer<GpuBufferSlice[], RenderPass.UniformUploader> consumer(int index) {
		if (index >= consumers.length) consumers = java.util.Arrays.copyOf(consumers, Math.max(index + 1, consumers.length * 2));
		BiConsumer<GpuBufferSlice[], RenderPass.UniformUploader> c = consumers[index];
		if (c == null) {
			c = (slices, uploader) -> uploader.upload("ChunkSection", slices[index]);
			consumers[index] = c;
		}
		return c;
	}

	private interface Sink {
		void draw(int firstQuad, int quads, int uniform);
	}

	/** Merges the visible ranges of an arena into as few draws as possible. */
	private static void merge(RegionArena arena, Sink sink) {
		Region.DrawList dl = arena.draws;
		dl.sort();
		int runStart = dl.visStart[0], runEnd = dl.visEnd[0], runSliceEnd = dl.sliceEnd[0], runUniform = dl.uniform[0];
		for (int i = 1; i <= dl.size; i++) {
			// neighbours in the buffer, or separated only by freed space that holds zeros; the skipped faces in
			// between face away from the camera and the GPU drops them (both layers are drawn with culling on)
			if (i < dl.size && dl.uniform[i] == runUniform
					&& (dl.sliceStart[i] == runSliceEnd || arena.gapIsEmpty(runSliceEnd, dl.sliceStart[i]))) {
				runEnd = dl.visEnd[i];
				runSliceEnd = dl.sliceEnd[i];
				continue;
			}
			sink.draw(runStart, runEnd - runStart, runUniform);
			arenaDraws++;
			maxIndices = Math.max(maxIndices, (runEnd - runStart) * 6);
			if (i < dl.size) {
				runStart = dl.visStart[i];
				runEnd = dl.visEnd[i];
				runSliceEnd = dl.sliceEnd[i];
				runUniform = dl.uniform[i];
			}
		}
	}

	private static float visibility(int uniform) {
		return uniform > 0 ? 1f : Float.intBitsToFloat(-1 - uniform);
	}

	/** Longest arena draw of the current frame, in indices. */
	public static int maxIndices() {
		return maxIndices;
	}

	public static int arenaDraws() {
		return arenaDraws;
	}

	public static int arenaSections() {
		return arenaSections;
	}

	private static void fail(String where, Throwable t) {
		if (failed) return;
		failed = true;
		dev.nitrogenium.core.Faults.report("regions");
		reloadRequested = true;
		Nitrogenium.LOGGER.error("[Nitrogenium] Region renderer disabled after an error in {}; falling back to vanilla terrain", where, t);
	}

	// ------------------------------------------------------------------ statistics

	/** End of the terrain draw list: GL draw calls and section layers in it. */
	public static void countDraws(int calls, int layers) {
		drawCalls = calls;
		sections = layers;
	}

	public static int lastDrawCalls() {
		return drawCalls;
	}

	public static int lastSectionsBatched() {
		return sections;
	}

	/** Regions for the shadow pass (render thread only): {@code regionAt(0 .. regionListSize() - 1)}. */
	static Region regionAt(int i) {
		return REGION_LIST.get(i);
	}

	static int regionListSize() {
		return REGION_LIST.size();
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
