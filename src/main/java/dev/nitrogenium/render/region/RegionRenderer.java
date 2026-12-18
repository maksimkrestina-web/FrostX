package dev.nitrogenium.render.region;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.DynamicUniforms;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.BuiltBuffer;
import net.minecraft.client.render.chunk.Buffers;
import net.minecraft.util.math.ChunkSectionPos;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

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
	@SuppressWarnings("unchecked")
	private static final ArrayList<Region>[] VISIBLE = new ArrayList[]{new ArrayList<>(), new ArrayList<>()};
	private static final ArrayList<RenderPass.RenderObject<Object>> OBJECTS = new ArrayList<>();
	private static final ArrayList<RegionArena> MAINTENANCE = new ArrayList<>();
	@SuppressWarnings("unchecked")
	private static BiConsumer<Object, RenderPass.UniformUploader>[] consumers = new BiConsumer[256];

	private static boolean failed;
	private static boolean reloadRequested;
	private static int frame;

	// per-frame collection state (render thread)
	private static List<Object> uniformList;
	private static DynamicUniforms.ChunkSectionsValue sectionValue;
	private static int sectionValueIndex = -1;
	private static int fadeValueFor = -1;
	private static int fadeValueIndex;
	private static int maxQuadEnd;
	private static BlockRenderLayer currentLayer;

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

	static int arenaIndex(BlockRenderLayer layer) {
		if (layer == BlockRenderLayer.SOLID) return 0;
		if (layer == BlockRenderLayer.CUTOUT) return 1;
		return -1;
	}

	// ------------------------------------------------------------------ build / upload

	/**
	 * Worker thread, right after a section layer was meshed: store positions relative to the region
	 * so the render thread does not have to touch every vertex during upload.
	 */
	public static void prepareOnWorker(BlockRenderLayer layer, BuiltBuffer built, int sectionX, int sectionY, int sectionZ) {
		if (!enabled() || arenaIndex(layer) < 0 || built.getSortedBuffer() != null) return;
		if (shift(built, (sectionX & 7) * 16, (sectionY & 3) * 16, (sectionZ & 7) * 16)) {
			((FaceRangeHolder) (Object) built).nitrogenium$setRegionShifted(true);
		}
	}

	/**
	 * Replaces {@code ChunkRenderData.upload} for opaque and cutout layers.
	 * Returns true when the layer was stored in a region arena (vanilla upload is skipped).
	 */
	public static boolean upload(Map<BlockRenderLayer, Buffers> buffersByLayer, BlockRenderLayer layer,
			BuiltBuffer built, long sectionPos) {
		FaceRangeHolder holder = (FaceRangeHolder) (Object) built;
		int sx = ChunkSectionPos.unpackX(sectionPos), sy = ChunkSectionPos.unpackY(sectionPos), sz = ChunkSectionPos.unpackZ(sectionPos);
		int dx = (sx & 7) * 16, dy = (sy & 3) * 16, dz = (sz & 7) * 16;
		int li = arenaIndex(layer);
		BuiltBuffer.DrawParameters params = built.getDrawParameters();
		boolean eligible = enabled() && li >= 0 && built.getSortedBuffer() == null
				&& params.mode() == VertexFormat.DrawMode.QUADS && params.vertexCount() >= 4
				&& params.format().equals(layer.getPipeline().getVertexFormat());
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
			ByteBuffer data = built.getBuffer();
			int stride = params.format().getVertexSize();
			if (data.remaining() != quads * 4 * stride) {
				shift(built, -dx, -dy, -dz);
				holder.nitrogenium$setRegionShifted(false);
				return false;
			}

			Buffers existing = buffersByLayer.get(layer);
			if (existing != null) {
				existing.getVertexBuffer().close();
				if (existing.getIndexBuffer() != null) existing.getIndexBuffer().close();
			}

			int rx = sx >> 3, ry = sy >> 2, rz = sz >> 3;
			long key = Region.key(rx, ry, rz);
			Region region = REGIONS.get(key);
			if (region == null) {
				region = new Region(key, rx, ry, rz);
				REGIONS.put(key, region);
			}
			RegionArena arena = region.arenas[li];
			if (arena == null || arena.quadBytes != stride * 4) {
				arena = new RegionArena(region, li, stride);
				try {
					var fmt = params.format();
					arena.positionOffset = fmt.contains(com.mojang.blaze3d.vertex.VertexFormatElement.POSITION)
							? fmt.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.POSITION) : 0;
					arena.uvOffset = fmt.contains(com.mojang.blaze3d.vertex.VertexFormatElement.UV0)
							? fmt.getOffset(com.mojang.blaze3d.vertex.VertexFormatElement.UV0) : -1;
				} catch (Throwable ignored) {
					// shadows fall back to position at offset 0 without alpha testing
				}
				region.arenas[li] = arena;
			}
			int local = ((sy & 3) * 8 + (sz & 7)) * 8 + (sx & 7);
			ArenaSlice slice = arena.allocate(sectionPos, local, quads, holder.nitrogenium$getFaceRanges());
			arena.write(slice, data);

			if (existing != null) {
				existing.setVertexBuffer(slice);
				existing.setIndexBuffer(null);
				existing.setIndexCount(quads * 6);
				existing.setIndexType(params.indexType());
			} else {
				buffersByLayer.put(layer, new Buffers(slice, null, quads * 6, params.indexType()));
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
	private static boolean shift(BuiltBuffer built, int dx, int dy, int dz) {
		BuiltBuffer.DrawParameters params = built.getDrawParameters();
		VertexFormat format = params.format();
		if (!format.contains(VertexFormatElement.POSITION)
				|| VertexFormatElement.POSITION.type() != VertexFormatElement.Type.FLOAT) return false;
		if (dx == 0 && dy == 0 && dz == 0) return true;
		ByteBuffer buf = built.getBuffer();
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
			MinecraftClient.getInstance().execute(() -> release(slice));
			return;
		}
		slice.arena.free(slice);
		if (!slice.arena.pendingMaintenance) {
			slice.arena.pendingMaintenance = true;
			MAINTENANCE.add(slice.arena);
		}
	}

	/** Releases emptied arenas and shrinks mostly empty ones (a few per frame). */
	private static void maintain() {
		for (int n = 0; n < 8 && !MAINTENANCE.isEmpty(); n++) {
			RegionArena arena = MAINTENANCE.remove(MAINTENANCE.size() - 1);
			arena.pendingMaintenance = false;
			Region region = arena.region;
			if (region.arenas[arena.layerIndex] != arena) continue;
			if (arena.maintain()) {
				region.arenas[arena.layerIndex] = null;
				if (region.isEmpty()) REGIONS.remove(region.key);
			}
		}
	}

	// ------------------------------------------------------------------ draw list collection

	/** Start of {@code WorldRenderer#renderBlockLayers}. */
	public static void beginFrame() {
		frame++;
		uniformList = null;
		sectionValue = null;
		sectionValueIndex = -1;
		fadeValueFor = -1;
		maxQuadEnd = 0;
		VISIBLE[0].clear();
		VISIBLE[1].clear();
		lastDrawCalls = drawCalls;
		lastSectionsBatched = sectionsBatched;
		drawCalls = 0;
		sectionsBatched = 0;
	}

	/** Start of every client frame (outside any render pass). */
	public static void onFrameStart(MinecraftClient client) {
		if (!MAINTENANCE.isEmpty()) {
			try {
				maintain();
			} catch (Throwable t) {
				fail("maintenance", t);
			}
		}
		if (reloadRequested) {
			reloadRequested = false;
			if (client.worldRenderer != null && client.world != null) client.worldRenderer.reload();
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
	 * {@code List.add} inside renderBlockLayers. Returns true if the element was consumed here:
	 * the section uniform (remembered, then added) or a draw of a region-arena section.
	 */
	@SuppressWarnings({"rawtypes", "unchecked"})
	public static boolean tryHandle(List list, Object element) {
		if (element instanceof DynamicUniforms.ChunkSectionsValue value) {
			uniformList = list;
			sectionValue = value;
			list.add(value);
			sectionValueIndex = list.size() - 1;
			return true;
		}
		if (!(element instanceof RenderPass.RenderObject<?> ro) || !(ro.vertexBuffer() instanceof ArenaSlice slice)) {
			return false;
		}
		if (slice.isClosed() || uniformList == null || sectionValue == null) return true;
		Region region = slice.arena.region;
		int li = slice.arena.layerIndex;

		int vs = 0, ve = slice.quads;
		FaceRanges ranges = slice.ranges;
		if (ranges != null && ranges.totalQuads == slice.quads) {
			long span = FaceCulling.visibleSpan(ranges);
			if (span < 0) return true; // every face points away from the camera
			vs = (int) (span >>> 32);
			ve = (int) span;
		}

		int uniform;
		if (sectionValue.visibility() < 1.0f) {
			// still fading in: own uniform block, but with the region origin
			if (fadeValueFor != sectionValueIndex) {
				fadeValueFor = sectionValueIndex;
				uniformList.add(regionValue(region, sectionValue.visibility()));
				fadeValueIndex = uniformList.size() - 1;
			}
			uniform = fadeValueIndex;
		} else {
			if (region.uniformFrame != frame) {
				region.uniformFrame = frame;
				uniformList.add(regionValue(region, 1.0f));
				region.uniformIndex = uniformList.size() - 1;
			}
			uniform = region.uniformIndex;
		}

		Region.DrawList dl = region.draws[li];
		if (dl.frame != frame) {
			dl.frame = frame;
			dl.size = 0;
			VISIBLE[li].add(region);
		}
		dl.add(slice.offset, slice.offset + slice.quads, slice.offset + vs, slice.offset + ve, uniform);
		maxQuadEnd = Math.max(maxQuadEnd, slice.offset + slice.quads);
		sectionsBatched++;
		return true;
	}

	private static DynamicUniforms.ChunkSectionsValue regionValue(Region region, float visibility) {
		return new DynamicUniforms.ChunkSectionsValue(sectionValue.modelView(), region.originX, region.originY,
				region.originZ, visibility, sectionValue.textureAtlasWidth(), sectionValue.textureAtlasHeight());
	}

	/**
	 * End of renderBlockLayers: grow the shared quad index buffer now, before any render pass
	 * holds on to it (growing it mid-pass would close the buffer vanilla is drawing with).
	 */
	public static void endCollect() {
		if (maxQuadEnd > 0) {
			RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS).getIndexBuffer(maxQuadEnd * 6);
		}
	}

	// ------------------------------------------------------------------ drawing

	public static void setCurrentLayer(Object layer) {
		currentLayer = layer instanceof BlockRenderLayer l ? l : null;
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
			RenderSystem.ShapeIndexBuffer seq = RenderSystem.getSequentialBuffer(VertexFormat.DrawMode.QUADS);
			GpuBuffer indexBuffer = seq.getIndexBuffer(maxQuadEnd * 6);
			VertexFormat.IndexType indexType = seq.getIndexType();
			boolean culls = currentLayer.getPipeline().isCull();
			OBJECTS.clear();
			for (Region region : VISIBLE[li]) {
				RegionArena arena = region.arenas[li];
				Region.DrawList dl = region.draws[li];
				if (arena == null || arena.buffer == null || dl.size == 0) continue;
				dl.sort();
				int boundUniform = -1;
				int runStart = dl.visStart[0], runEnd = dl.visEnd[0], runSliceEnd = dl.sliceEnd[0], runUniform = dl.uniform[0];
				for (int i = 1; i <= dl.size; i++) {
					if (i < dl.size) {
						boolean adjacent = dl.sliceStart[i] == runSliceEnd && dl.uniform[i] == runUniform
								&& (culls || (runEnd == runSliceEnd && dl.visStart[i] == dl.sliceStart[i]));
						if (adjacent) {
							// the skipped faces in between face away from the camera: the GPU drops them
							runEnd = dl.visEnd[i];
							runSliceEnd = dl.sliceEnd[i];
							continue;
						}
					}
					BiConsumer consumer = runUniform != boundUniform ? consumer(runUniform) : null;
					boundUniform = runUniform;
					OBJECTS.add(new RenderPass.RenderObject<>(0, arena.buffer, null, null,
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

	/** Regions for the shadow pass (render thread only). */
	static Iterable<Region> regions() {
		return REGIONS.values();
	}

	public static int regionCount() {
		return REGIONS.size();
	}

	public static int repackCount() {
		return repacks;
	}

	public static long arenaBytes() {
		long b = 0;
		for (Region r : REGIONS.values()) {
			for (RegionArena a : r.arenas) if (a != null) b += a.bytes();
		}
		return b;
	}

	public static long usedBytes() {
		long b = 0;
		for (Region r : REGIONS.values()) {
			for (RegionArena a : r.arenas) if (a != null) b += (long) a.used * a.quadBytes;
		}
		return b;
	}
}
