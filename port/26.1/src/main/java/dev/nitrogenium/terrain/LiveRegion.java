package dev.nitrogenium.terrain;

import dev.nitrogenium.mesh.Tints;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.DebugLevelSource;
import net.minecraft.world.level.material.FluidState;

import java.util.Map;

/**
 * The blocks a worker needs for one section: the section and the 26 around it, read where they are instead of being
 * copied by the main thread first. If the world changes meanwhile the mesh is thrown away or made again anyway: the
 * change marks the section.
 */
public final class LiveRegion extends RenderSectionRegion {
	public static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final SectionCopy[] NONE = new SectionCopy[27];

	private final int minX, minY, minZ;
	@SuppressWarnings("unchecked")
	private final PalettedContainer<BlockState>[] states = new PalettedContainer[27];
	private final Map<BlockPos, BlockEntity> entities;
	private final boolean debug;
	/** Null: the game mixes the colours. */
	private final Tints tints;

	public LiveRegion(ClientLevel level, int x, int y, int z, Map<BlockPos, BlockEntity> entities, Tints tints) {
		super(level, x - 1, y - 1, z - 1, NONE);
		this.entities = entities;
		this.tints = tints;
		if (tints != null) tints.begin(x, y, z);
		minX = x - 1 << 4;
		minY = y - 1 << 4;
		minZ = z - 1 << 4;
		debug = level.isDebug();
		if (debug) return;
		for (int k = 0; k < 3; k++) {
			for (int i = 0; i < 3; i++) {
				LevelChunk chunk = level.getChunk(x + i - 1, z + k - 1);
				LevelChunkSection[] sections = chunk.getSections();
				for (int j = 0; j < 3; j++) {
					int at = chunk.getSectionIndexFromSectionY(y + j - 1);
					if (at < 0 || at >= sections.length) continue;
					LevelChunkSection s = sections[at];
					if (s != null && !s.hasOnlyAir()) states[(j * 3 + k) * 3 + i] = s.getStates();
				}
			}
		}
	}

	@Override
	public BlockState getBlockState(BlockPos pos) {
		return state(pos.getX(), pos.getY(), pos.getZ());
	}

	public BlockState state(int x, int y, int z) {
		if (debug) return y == 60 ? Blocks.BARRIER.defaultBlockState() : y == 70 ? DebugLevelSource.getBlockStateFor(x, z) : AIR;
		x -= minX;
		y -= minY;
		z -= minZ;
		PalettedContainer<BlockState> s = states[((y >> 4) * 3 + (z >> 4)) * 3 + (x >> 4)];
		return s == null ? AIR : s.get(x & 15, y & 15, z & 15);
	}

	/** Blocks of one of the 27 sections ({@code (y * 3 + z) * 3 + x}, from the lowest corner), null if there is only air. */
	public PalettedContainer<BlockState> blocks(int section) {
		return states[section];
	}

	@Override
	public FluidState getFluidState(BlockPos pos) {
		return getBlockState(pos).getFluidState();
	}

	@Override
	public int getBlockTint(BlockPos pos, ColorResolver resolver) {
		return tints == null ? super.getBlockTint(pos, resolver) : tints.at(pos, resolver);
	}

	@Override
	public BlockEntity getBlockEntity(BlockPos pos) {
		return entities.isEmpty() ? null : entities.get(pos);
	}
}
