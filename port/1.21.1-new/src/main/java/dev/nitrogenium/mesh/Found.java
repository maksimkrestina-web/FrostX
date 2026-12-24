package dev.nitrogenium.mesh;

import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.List;

/** Block entities of a section, and those that are drawn wherever one looks (the game keeps a list of its own for these; null: none). */
public record Found(BlockEntity[] near, BlockEntity[] far) {
	public static Found of(List<BlockEntity> near, List<BlockEntity> far) {
		return new Found(near.toArray(new BlockEntity[0]), far.isEmpty() ? null : far.toArray(new BlockEntity[0]));
	}
}
