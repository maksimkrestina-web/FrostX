package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import net.minecraft.client.render.chunk.RenderedChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.atomic.AtomicInteger;

@Mixin(RenderedChunk.class)
public abstract class RenderedChunkSnapshotMixin implements SnapshotPool.Snapshot {
	@Unique
	private final AtomicInteger nitrogenium$refs = new AtomicInteger();
	@Unique
	private volatile long[][] nitrogenium$arrays;

	@Override
	public AtomicInteger nitrogenium$refs() {
		return nitrogenium$refs;
	}

	@Override
	public long[][] nitrogenium$arrays() {
		return nitrogenium$arrays;
	}

	@Override
	public void nitrogenium$setArrays(long[][] arrays) {
		this.nitrogenium$arrays = arrays;
	}
}
