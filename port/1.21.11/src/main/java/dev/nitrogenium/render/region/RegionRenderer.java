package dev.nitrogenium.render.region;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicUniforms;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionBuffers;
import net.minecraft.core.SectionPos;

/**
 * Nitrogenium region renderer: the Sodium-style terrain path, built on Minecraft's own GPU API.
 * <p>
 * Vanilla gives every chunk section its own vertex buffer and its own uniform block, so each
 * section costs a buffer switch, five vertex-attribute setups, a uniform binding and a draw call;
 * through GLES translators (MobileGlues, GL4ES) these state changes dominate the frame. Here the
 * opaque and cutout meshes of 8×4×8 sections live in one shared buffer per layer, vertex
 * positions are stored relative to the region instead of the section, and the whole region uses
 * ONE uniform block. Sections that are next to each other in the buffer are drawn with a single
 * call. Vanilla's shaders, pipelines, visibility graph and frustum culling are used unchanged, so
 * resource-pack core shaders keep working. Translucent and tripwire layers stay on vanilla's path
 * because they need per-section index sorting.
 */
public final class RegionRenderer {
	static final int ARENA_LAYERS = 2;

	private static final Long2ObjectOpenHashMap<Region> REGIONS = new Long2ObjectOpenHashMap<>();
	/** The same regions as a list: indexed loops (shadow pass, statistics) allocate no iterator. */
	private static final ArrayList<Region> REGION_LIST = new ArrayList<>();
	/** Arenas with draws this frame, per layer. */
	@SuppressWarnings("unchecked")
	private static final ArrayList<RegionArena>[] VISIBLE = new ArrayList[]{new ArrayList<>(), new ArrayList<>()};
	private static final ArrayList<RenderPass.Draw<Object>> OBJECTS = new ArrayList<>();
	private static final ArrayList<RegionArena> MAINTENANCE = new ArrayList<>();
	/** Arenas with freed ranges that still hold old geometry (zeroed a little every frame). */
	private static final ArrayList<RegionArena> ZERO_QUEUE = new ArrayList<>();
	/** Bytes of freed arena space overwritten with zeros per frame at most. */
	private static final long ZERO_BYTES_PER_FRAME = 1L << 20;
	/** Source of zeros for those writes (64 KB, written in chunks of that size). */
	private static java.nio.ByteBuffer zeros;
	@SuppressWarnings("unchecked")
	private static BiConsumer<Object, RenderPass.UniformUploader>[] consumers = new BiConsumer[256];

	private static boolean failed;
	private static boolean reloadRequested;
	private static int frame;

	// per-frame collection state (render thread)
	private static int maxQuadEnd;
	private static ChunkSectionLayer currentLayer;

	// statistics
	static int repacks;
	private static int drawCalls, lastDrawCalls;
	private static int sectionsBatched, lastSectionsBatched;

	private RegionRenderer() {
	}

	/** Whether new section meshes should go into region arenas. */
	public static boolean enabled() {
		// with Sodium drawing the world (companion mode) there are no region arenas at all
		return !failed && dev.nitrogenium.compat.Compat.ownTerrain()
				&& NitrogeniumConfig.get().drawBackend != NitrogeniumConfig.DrawBackend.VANILLA;
	}

	public static int arenaIndex(ChunkSectionLayer layer) {
		if (layer == ChunkSectionLayer.SOLID) return 0;
		if (layer == ChunkSectionLayer.CUTOUT) return 1;
		return -1;
	}

	// ------------------------------------------------------------------ build / upload

	/**
	 * Worker thread, right after a section layer was meshed: store positions relative to the region
	 * so the render thread does not have to touch every vertex during upload.
	 */
	public static void prepareOnWorker(ChunkSectionLayer layer, MeshData built, int sectionX, int sectionY, int sectionZ) {
		if (!enabled() || arenaIndex(layer) < 0 || built.indexBuffer() != null) return;
		if (shift(built, (sectionX & 7) * 16, (sectionY & 3) * 16, (sectionZ & 7) * 16)) {
			((FaceRangeHolder) (Object) built).nitrogenium$setRegionShifted(true);
		}
	}

	/**
	 * Replaces {@code ChunkRenderData.upload} for opaque and cutout layers.
	 * Returns true when the layer was stored in a region arena (vanilla upload is skipped).
	 */
	public static boolean upload(Map<ChunkSectionLayer, SectionBuffers> buffersByLayer, ChunkSectionLayer layer,
			MeshData built, long sectionPos) {
		FaceRangeHolder holder = (FaceRangeHolder) (Object) built;
		int sx = SectionPos.x(sectionPos), sy = SectionPos.y(sectionPos), sz = SectionPos.z(sectionPos);
		int dx = (sx & 7) * 16, dy = (sy & 3) * 16, dz = (sz & 7) * 16;
		int li = arenaIndex(layer);
		MeshData.DrawState params = built.drawState();
		boolean eligible = enabled() && li >= 0 && built.indexBuffer() == null
				&& params.mode() == VertexFormat.Mode.QUADS && params.vertexCount() >= 4
				&& params.format().equals(layer.pipeline().getVertexFormat());
		int stride = params.format().getVertexSize();
		int rx = sx >> 3, ry = sy >> 2, rz = sz >> 3;
		long key = Region.key(rx, ry, rz);
		Region region = eligible ? REGIONS.get(key) : null;
		if (eligible && region != null && region.arenas[li] != null && region.arenas[li].quadBytes != stride * 4) {
			RegionArena other = region.arenas[li];
			if (other.live.isEmpty()) {
				// an emptied arena of another vertex size: free it now instead of leaking its buffer
				other.close();
				region.arenas[li] = null;
			} else {
				// sections of another vertex size still live here: this one takes vanilla's path
				eligible = false;
			}
		}
		if (!eligible) {
			if (holder.nitrogenium$isRegionShifted()) {
				// built for the region path but uploaded through vanilla: back to section-relative positions
				shift(built, -dx, -dy, -dz);
				holder.nitrogenium$setRegionShifted(false);
			}
			return false;
		}
		try {
			if (!holder.nitrogenium$isRegionShifted()) {
				if (!shift(built, dx, dy, dz)) return false;
				holder.nitrogenium$setRegionShifted(true);
			}
			int quads = params.vertexCount() / 4;
			ByteBuffer data = built.vertexBuffer();
			if (data.remaining() != quads * 4 * stride) {
				shift(built, -dx, -dy, -dz);
				holder.nitrogenium$setRegionShifted(false);
				return false;
			}

			if (region == null) {
				region = new Region(key, rx, ry, rz);
				REGIONS.put(key, region);
				REGION_LIST.add(region);
			}
			RegionArena arena = region.arenas[li];
			if (arena == null) {
				arena = new RegionArena(region, li, stride);
				try {
					var fmt = params.format();
					arena.positionOffset = fmt.contains(com.mojang.blaze3d.vertex.VertexFormatElement.POSITION)
							? fmt.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.POSITION) : 0;
					arena.colorOffset = fmt.contains(com.mojang.blaze3d.vertex.VertexFormatElement.COLOR)
							? fmt.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.COLOR) : -1;
					arena.uvOffset = fmt.contains(com.mojang.blaze3d.vertex.VertexFormatElement.UV0)
							? fmt.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.UV0) : -1;
				} catch (Throwable ignored) {
					// shadows fall back to position at offset 0 without alpha testing
				}
				region.arenas[li] = arena;
			}

			// the previous mesh of this section: freed first, its place is offered back to the new one
			SectionBuffers existing = buffersByLayer.get(layer);
			int hint = -1;
			if (existing != null) {
				if (existing.getVertexBuffer() instanceof ArenaSlice old && old.arena == arena && !old.isClosed()) hint = old.offset;
				existing.getVertexBuffer().close();
				if (existing.getIndexBuffer() != null) existing.getIndexBuffer().close();
			}
			int local = ((sy & 3) * 8 + (sz & 7)) * 8 + (sx & 7);
			ArenaSlice slice = arena.allocate(sectionPos, local, quads, holder.nitrogenium$getFaceRanges(), hint);
			arena.write(slice, data);
			SunShadows.terrainChanged(sectionPos);
			if ((Object) slice instanceof dev.nitrogenium.render.terrain.FaceRangeCarrier c) c.nitrogenium$setAnimMask(holder.nitrogenium$getAnimMask());

			if (existing != null) {
				existing.setVertexBuffer(slice);
				existing.setIndexBuffer(null);
				existing.setIndexCount(quads * 6);
				existing.setIndexType(params.indexType());
			} else {
				buffersByLayer.put(layer, new SectionBuffers(slice, null, quads * 6, params.indexType()));
			}
			return true;
		} catch (Throwable t) {
			fail("upload", t);
			if (holder.nitrogenium$isRegionShifted()) {
				shift(built, -dx, -dy, -dz);
				holder.nitrogenium$setRegionShifted(false);
			}
			return false;
		}
	}

	/** Adds (dx, dy, dz) to every vertex position. */
	private static boolean shift(MeshData built, int dx, int dy, int dz) {
		MeshData.DrawState params = built.drawState();
		VertexFormat format = params.format();
		if (!format.contains(VertexFormatElement.POSITION)
				|| VertexFormatElement.POSITION.type() != VertexFormatElement.Type.FLOAT) return false;
		if (dx == 0 && dy == 0 && dz == 0) return true;
		ByteBuffer buf = built.vertexBuffer();
		if (buf.isReadOnly()) return false;
		ByteBuffer b = buf.duplicate().order(ByteOrder.nativeOrder());
		int stride = format.getVertexSize();
		int p = buf.position() + format.getOffset(VertexFormatElement.POSITION);
		int vertices = params.vertexCount();
		if (buf.remaining() < vertices * stride) return false;
		for (int v = 0; v < vertices; v++, p += stride) {
			b.putFloat(p, b.getFloat(p) + dx);
			b.putFloat(p + 4, b.getFloat(p + 4) + dy);
			b.putFloat(p + 8, b.getFloat(p + 8) + dz);
		}
		return true;
	}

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
	 * overwrite up to {@link #ZERO_BYTES_PER_FRAME} of freed space with zeros so draws can run across
	 * it. Holes are not compacted away: once zeroed they cost nothing (a model of streaming and
	 * rebuilds showed the same draw count with and without compaction, at 50x the GPU copies with it).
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
			if (zeros == null) zeros = java.nio.ByteBuffer.allocateDirect(64 * 1024);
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

	/**
	 * Client thread, after a disconnect: every arena buffer is freed now. Normally the game has closed
	 * every section by then and the arenas are gone already; anything left (a section the game never
	 * closed) would otherwise keep its GPU memory until the next world.
	 */
	public static void onWorldLeave() {
		// runs a little after the disconnect; if a new world is already there, its arenas are in use
		if (Minecraft.getInstance().level != null) return;
		int leftover = 0;
		for (int i = 0, n = REGION_LIST.size(); i < n; i++) {
			Region r = REGION_LIST.get(i);
			r.dead = true;
			for (RegionArena a : r.arenas) {
				if (a == null) continue;
				leftover += a.live.size();
				a.close();
			}
		}
		if (leftover > 0) {
			Nitrogenium.LOGGER.debug("[Nitrogenium] Freed {} region arenas' buffers on leaving the world ({} sections still open)",
					REGION_LIST.size(), leftover);
		}
		REGIONS.clear();
		REGION_LIST.clear();
		MAINTENANCE.clear();
		ZERO_QUEUE.clear();
		VISIBLE[0].clear();
		VISIBLE[1].clear();
	}

	// ------------------------------------------------------------------ draw list collection

	/** Start of {@code WorldRenderer#renderBlockLayers}. */
	public static void beginFrame() {
		frame++;
		maxQuadEnd = 0;
		VISIBLE[0].clear();
		VISIBLE[1].clear();
		lastDrawCalls = drawCalls;
		lastSectionsBatched = sectionsBatched;
		drawCalls = 0;
		sectionsBatched = 0;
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

	/** Rebuild all sections with the current settings (after the draw backend was changed). */
	public static void requestReload() {
		reloadRequested = true;
	}

	/** Vanilla section draws issued in a layer pass (for the statistics). */
	public static void countVanillaDraws(int n) {
		drawCalls += n;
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
		dev.nitrogenium.render.anim.AnimationVisibility.markDrawn(((dev.nitrogenium.render.terrain.FaceRangeCarrier) (Object) slice).nitrogenium$getAnimMask());
		Region.DrawList dl = slice.arena.draws;
		if (dl.frame != frame) {
			dl.frame = frame;
			dl.size = 0;
			VISIBLE[slice.arena.layerIndex].add(slice.arena);
		}
		// fully visible sections share the region's uniform block; fading ones get their own in emitUniforms
		int uniform = visibility >= 1f ? 1 : -1 - Float.floatToIntBits(Math.max(0f, visibility));
		dl.add(slice.offset, slice.offset + slice.quads, slice.offset + vs, slice.offset + ve, uniform);
		maxQuadEnd = Math.max(maxQuadEnd, slice.offset + slice.quads);
		sectionsBatched++;
	}

	/** End of the section loop: one uniform block per visible region (and per section still fading in). */
	public static void emitUniforms(List<DynamicUniforms.ChunkSectionInfo> infos, org.joml.Matrix4fc modelView) {
		if (VISIBLE[0].isEmpty() && VISIBLE[1].isEmpty()) return;
		var atlas = Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
		int width = atlas.getWidth(0), height = atlas.getHeight(0);
		for (ArrayList<RegionArena> visible : VISIBLE) {
			for (int a = 0, n = visible.size(); a < n; a++) {
				RegionArena arena = visible.get(a);
				Region region = arena.region;
				Region.DrawList dl = arena.draws;
				for (int i = 0; i < dl.size; i++) {
					if (dl.uniform[i] < 0) {
						float visibility = Float.intBitsToFloat(-1 - dl.uniform[i]);
						dl.uniform[i] = infos.size();
						infos.add(new DynamicUniforms.ChunkSectionInfo(modelView, region.originX, region.originY, region.originZ, visibility, width, height));
						continue;
					}
					if (region.uniformFrame != frame) {
						region.uniformFrame = frame;
						region.uniformIndex = infos.size();
						infos.add(new DynamicUniforms.ChunkSectionInfo(modelView, region.originX, region.originY, region.originZ, 1f, width, height));
					}
					dl.uniform[i] = region.uniformIndex;
				}
			}
		}
	}

	/**
	 * End of renderBlockLayers: grow the shared quad index buffer now, before any render pass
	 * holds on to it (growing it mid-pass would close the buffer vanilla is drawing with).
	 */
	public static void endCollect() {
		if (maxQuadEnd > 0) {
			RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS).getBuffer(maxQuadEnd * 6);
		}
	}

	// ------------------------------------------------------------------ drawing

	public static void setCurrentLayer(Object layer) {
		currentLayer = layer instanceof ChunkSectionLayer l ? l : null;
	}

	public static boolean hasDraws() {
		int li = currentLayer == null ? -1 : arenaIndex(currentLayer);
		return li >= 0 && !VISIBLE[li].isEmpty();
	}

	/** Called inside the vanilla render pass of a layer, after vanilla's own section draws. */
	@SuppressWarnings({"rawtypes", "unchecked"})
	public static void drawLayer(RenderPass pass, Collection<String> uniformNames, Object userData) {
		int li = currentLayer == null ? -1 : arenaIndex(currentLayer);
		if (li < 0 || VISIBLE[li].isEmpty()) return;
		try {
			RenderSystem.AutoStorageIndexBuffer seq = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
			GpuBuffer indexBuffer = seq.getBuffer(maxQuadEnd * 6);
			VertexFormat.IndexType indexType = seq.type();
			boolean culls = currentLayer.pipeline().isCull();
			OBJECTS.clear();
			ArrayList<RegionArena> visible = VISIBLE[li];
			for (int a = 0, na = visible.size(); a < na; a++) {
				RegionArena arena = visible.get(a);
				Region.DrawList dl = arena.draws;
				if (arena.buffer == null || arena.region.dead || dl.size == 0) continue;
				dl.sort();
				int boundUniform = -1;
				int runStart = dl.visStart[0], runEnd = dl.visEnd[0], runSliceEnd = dl.sliceEnd[0], runUniform = dl.uniform[0];
				for (int i = 1; i <= dl.size; i++) {
					if (i < dl.size) {
						// neighbours in the buffer, or separated only by freed space that holds zeros
						boolean contiguous = dl.sliceStart[i] == runSliceEnd || arena.gapIsEmpty(runSliceEnd, dl.sliceStart[i]);
						boolean mergeable = contiguous && dl.uniform[i] == runUniform
								&& (culls || (runEnd == runSliceEnd && dl.visStart[i] == dl.sliceStart[i]));
						if (mergeable) {
							// the skipped faces in between face away from the camera: the GPU drops them;
							// zeroed quads in a hole draw nothing
							runEnd = dl.visEnd[i];
							runSliceEnd = dl.sliceEnd[i];
							continue;
						}
					}
					BiConsumer consumer = runUniform != boundUniform ? consumer(runUniform) : null;
					boundUniform = runUniform;
					OBJECTS.add(new RenderPass.Draw<>(0, arena.buffer, null, null,
							runStart * 6, (runEnd - runStart) * 6, consumer));
					if (i < dl.size) {
						runStart = dl.visStart[i];
						runEnd = dl.visEnd[i];
						runSliceEnd = dl.sliceEnd[i];
						runUniform = dl.uniform[i];
					}
				}
			}
			if (!OBJECTS.isEmpty()) {
				drawCalls += OBJECTS.size();
				pass.drawMultipleIndexed((Collection) OBJECTS, indexBuffer, indexType, uniformNames, userData);
			}
		} catch (Throwable t) {
			fail("draw", t);
		} finally {
			OBJECTS.clear();
		}
	}

	@SuppressWarnings("unchecked")
	private static BiConsumer<Object, RenderPass.UniformUploader> consumer(int index) {
		if (index >= consumers.length) consumers = java.util.Arrays.copyOf(consumers, Math.max(index + 1, consumers.length * 2));
		BiConsumer<Object, RenderPass.UniformUploader> c = consumers[index];
		if (c == null) {
			c = (slices, uploader) -> uploader.upload("ChunkSection", ((GpuBufferSlice[]) slices)[index]);
			consumers[index] = c;
		}
		return c;
	}

	private static void fail(String where, Throwable t) {
		if (failed) return;
		failed = true;
		dev.nitrogenium.core.Faults.report("regions");
		reloadRequested = true;
		Nitrogenium.LOGGER.error("[Nitrogenium] Region renderer disabled after an error in {}; falling back to vanilla terrain", where, t);
	}

	// ------------------------------------------------------------------ statistics

	public static int lastDrawCalls() {
		return lastDrawCalls;
	}

	public static int lastSectionsBatched() {
		return lastSectionsBatched;
	}

	/** Regions for the shadow pass (render thread only): {@code regionAt(0 .. regionCount() - 1)}. */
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

	public static long usedBytes() {
		long b = 0;
		for (Region r : REGION_LIST) {
			for (RegionArena a : r.arenas) if (a != null) b += (long) a.used * a.quadBytes;
		}
		return b;
	}
}
