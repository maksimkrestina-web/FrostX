package dev.nitrogenium.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.vertex.VertexSorting;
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
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A world of the game, for the engine. */
final class LevelHost implements Host {
	final ClientLevel level;
	private final Format[] formats;
	private final boolean[] sorted;
	/** Block entities of each section that has some, and those that are drawn wherever one looks. */
	final BlockEntity[][] entities, everywhere;

	private record Found(BlockEntity[] near, BlockEntity[] far) {
	}

	LevelHost(ClientLevel level, int slots, Format[] formats, boolean[] sorted) {
		this.level = level;
		this.formats = formats;
		this.sorted = sorted;
		entities = new BlockEntity[slots][];
		everywhere = new BlockEntity[slots][];
	}

	@Override
	public boolean ready(int x, int z) {
		for (int k = z - 1; k <= z + 1; k++) {
			for (int i = x - 1; i <= x + 1; i++) {
				ChunkAccess chunk = level.getChunk(i, k, ChunkStatus.FULL, false);
				if (chunk == null || !level.getLightEngine().lightOnInSection(SectionPos.of(i, 0, k))) return false;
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
		Found f = (Found) payload;
		BlockEntity[] far = f == null ? null : f.far, had = everywhere[slot];
		entities[slot] = f == null ? null : f.near;
		everywhere[slot] = far;
		if (far != null || had != null) {
			Minecraft.getInstance().levelRenderer.updateGlobalBlockEntities(had == null ? List.of() : List.of(had), far == null ? List.of() : List.of(far));
		}
	}

	@Override
	public Worker worker() {
		return new Builder();
	}

	private final class Builder implements Worker {
		private final SectionBufferBuilderPack buffers = new SectionBufferBuilderPack();
		private final SectionCompiler compiler = new SectionCompiler(Minecraft.getInstance().getBlockRenderer(), Minecraft.getInstance().getBlockEntityRenderDispatcher());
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
				for (Map.Entry<RenderType, MeshData> e : results.renderedLayers.entrySet()) {
					MeshData data = e.getValue();
					int i = TerrainPass.index(e.getKey());
					if (i < 0) continue;
					if (context != null) MaterialTagger.tag(data, context, sorted[i]);
					int animated = AnimationVisibility.scan(data);
					mesh.animations |= animated == 0 ? AnimationVisibility.UNKNOWN : animated & ~AnimationVisibility.COMPUTED;
					ByteBuffer vertices = data.vertexBuffer();
					packer.pack(mesh, i, sorted[i], formats[i], source(data.drawState().format()), MemoryUtil.memAddress(vertices), data.drawState().vertexCount() / 4,
							(float) (camera.x() - ox), (float) (camera.y() - oy), (float) (camera.z() - oz));
				}
				mesh.links = links(results);
				if (!results.blockEntities.isEmpty()) {
					// the game would draw the far ones a second time with their section
					List<BlockEntity> far = results.globalBlockEntities;
					if (!far.isEmpty()) results.blockEntities.removeAll(far);
					mesh.payload = new Found(results.blockEntities.toArray(new BlockEntity[0]), far.isEmpty() ? null : far.toArray(new BlockEntity[0]));
				}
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
				source = new Packer.Source(f.getVertexSize(), f.getOffset(VertexFormatElement.POSITION), f.getOffset(VertexFormatElement.COLOR),
						f.getOffset(VertexFormatElement.UV0), f.getOffset(VertexFormatElement.UV2));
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
