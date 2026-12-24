package dev.nitrogenium.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.nitrogenium.compat.VertexLayout;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.engine.Host;
import dev.nitrogenium.engine.Mesh;
import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.mixin.render.terrain.VisibilitySetAccessor;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.terrain.BlockLightColors;
import dev.nitrogenium.render.terrain.MaterialTagger;
import dev.nitrogenium.render.terrain.SectionContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/** A world of the game, for the engine. */
final class LevelHost implements Host {
	final ClientLevel level;
	private final Format[] formats;
	private final boolean[] sorted;
	/** Block entities of each section that has some. */
	final BlockEntity[][] entities;
	private volatile SectionCompiler compiler;

	LevelHost(ClientLevel level, int slots, Format[] formats, boolean[] sorted) {
		this.level = level;
		this.formats = formats;
		this.sorted = sorted;
		entities = new BlockEntity[slots][];
		renew();
	}

	/** Settings or models are others: they are part of the game's compiler. */
	void renew() {
		Minecraft client = Minecraft.getInstance();
		var models = client.getModelManager();
		compiler = new SectionCompiler(client.options.ambientOcclusion().get(), client.options.cutoutLeaves().get(), models.getBlockStateModelSet(), models.getFluidStateModelSet(),
				client.getBlockColors());
	}

	@Override
	public boolean ready(int x, int z) {
		for (int k = z - 1; k <= z + 1; k++) {
			for (int i = x - 1; i <= x + 1; i++) {
				ChunkAccess chunk = level.getChunk(i, k, ChunkStatus.FULL, false);
				if (chunk == null || !level.getLightEngine().lightOnInColumn(SectionPos.getZeroNode(i, k))) return false;
			}
		}
		return true;
	}

	@Override
	public boolean empty(int x, int y, int z) {
		if (level.isDebug()) return y != 60 >> 4 && y != 70 >> 4;
		LevelChunk chunk = level.getChunk(x, z);
		LevelChunkSection[] sections = chunk.getSections();
		int at = chunk.getSectionIndexFromSectionY(y);
		return at < 0 || at >= sections.length || sections[at].hasOnlyAir();
	}

	/** Block entities in the section and one block around it: their map in the chunk belongs to the main thread. */
	@Override
	public Object prepare(int x, int y, int z) {
		Map<BlockPos, BlockEntity> found = Map.of();
		int x0 = (x << 4) - 1, y0 = (y << 4) - 1, z0 = (z << 4) - 1;
		for (int k = z - 1; k <= z + 1; k++) {
			for (int i = x - 1; i <= x + 1; i++) {
				Map<BlockPos, BlockEntity> all = level.getChunk(i, k).getBlockEntities();
				if (all.isEmpty()) continue;
				for (BlockEntity e : all.values()) {
					BlockPos p = e.getBlockPos();
					if (p.getY() < y0 || p.getY() > y0 + 17 || p.getX() < x0 || p.getX() > x0 + 17 || p.getZ() < z0 || p.getZ() > z0 + 17) continue;
					if (found.isEmpty()) found = new HashMap<>();
					found.put(p, e);
				}
			}
		}
		return found;
	}

	@Override
	public void installed(int slot, Object payload) {
		entities[slot] = (BlockEntity[]) payload;
	}

	/** Blocks the game shows on their own until their section is made again. */
	@Override
	public void shown(int x, int y, int z, long started) {
		Minecraft.getInstance().levelRenderer.removeTransientBlocksInSection(SectionPos.asLong(x, y, z), Util.getNanos() - (System.nanoTime() - started));
	}

	@Override
	public Worker worker() {
		return new Builder();
	}

	private final class Builder implements Worker {
		private final SectionBufferBuilderPack buffers = new SectionBufferBuilderPack();
		private final Packer packer = new Packer();
		private VertexFormat known;
		private Packer.Source source;

		@Override
		@SuppressWarnings("unchecked")
		public void build(Mesh mesh, Object prepared, Camera camera) {
			LiveRegion region = new LiveRegion(level, mesh.x, mesh.y, mesh.z, (Map<BlockPos, BlockEntity>) prepared);
			int ox = mesh.x << 4, oy = mesh.y << 4, oz = mesh.z << 4;
			BlockLightColors.scan(region, ox, oy, oz);
			SectionContext.begin(region, ox, oy, oz);
			SectionCompiler.Results results = null;
			try {
				results = compiler.compile(SectionPos.of(mesh.x, mesh.y, mesh.z), region, VertexSorting.DISTANCE_TO_ORIGIN, buffers);
				SectionContext context = SectionContext.current();
				for (Map.Entry<ChunkSectionLayer, MeshData> e : results.renderedLayers.entrySet()) {
					ChunkSectionLayer layer = e.getKey();
					MeshData data = e.getValue();
					int i = layer.ordinal();
					if (context != null) MaterialTagger.tag(data, context, layer == ChunkSectionLayer.TRANSLUCENT);
					int animated = AnimationVisibility.scan(data);
					mesh.animations |= animated == 0 ? AnimationVisibility.UNKNOWN : animated & ~AnimationVisibility.COMPUTED;
					ByteBuffer vertices = data.vertexBuffer();
					packer.pack(mesh, i, sorted[i], formats[i], source(data.drawState().format()), MemoryUtil.memAddress(vertices), data.drawState().vertexCount() / 4,
							(float) (camera.x() - ox), (float) (camera.y() - oy), (float) (camera.z() - oz));
				}
				mesh.links = links(results);
				if (!results.blockEntities.isEmpty()) mesh.payload = results.blockEntities.toArray(new BlockEntity[0]);
				results.release();
				buffers.clearAll();
			} catch (Throwable t) {
				buffers.discardAll();
				throw t;
			} finally {
				SectionContext.end();
			}
		}

		private Packer.Source source(VertexFormat f) {
			if (f != known) {
				known = f;
				source = new Packer.Source(f.getVertexSize(), VertexLayout.offset(f, VertexLayout.Attr.POSITION), VertexLayout.offset(f, VertexLayout.Attr.COLOR),
						VertexLayout.offset(f, VertexLayout.Attr.UV0), VertexLayout.offset(f, VertexLayout.Attr.UV2));
			}
			return source;
		}

		@Override
		public void close() {
			buffers.close();
		}

		private static long links(SectionCompiler.Results results) {
			BitSet data = ((VisibilitySetAccessor) results.visibilitySet).nitrogenium$data();
			long[] words = data.toLongArray();
			return words.length == 0 ? 0L : words[0];
		}
	}
}
