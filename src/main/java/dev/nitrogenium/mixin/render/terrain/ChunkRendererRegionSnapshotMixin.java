package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import net.minecraft.client.render.chunk.ChunkRendererRegion;
import net.minecraft.client.render.chunk.RenderedChunk;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicBoolean;

/** A region holds one reference to each pooled snapshot it reads, until its section build returns. */
@Mixin(ChunkRendererRegion.class)
public abstract class ChunkRendererRegionSnapshotMixin implements SnapshotPool.RegionSnapshots {
	@Shadow
	@Final
	private RenderedChunk[] renderedChunks;

	@Unique
	private final AtomicBoolean nitrogenium$counted = new AtomicBoolean();

	@Inject(method = "<init>", at = @At("RETURN"))
	private void nitrogenium$retainSnapshots(World world, int x, int y, int z, RenderedChunk[] chunks, CallbackInfo ci) {
		SnapshotPool.retain(renderedChunks);
		nitrogenium$counted.set(true);
	}

	@Override
	public Object[] nitrogenium$snapshots() {
		return renderedChunks;
	}

	@Override
	public boolean nitrogenium$takeRelease() {
		return nitrogenium$counted.compareAndSet(true, false);
	}
}
