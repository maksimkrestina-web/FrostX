package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.client.multiplayer.ClientLevel;

/** A region holds one reference to each pooled snapshot it reads, until its section build returns. */
@Mixin(RenderSectionRegion.class)
public abstract class ChunkRendererRegionSnapshotMixin implements SnapshotPool.RegionSnapshots {
	@Shadow
	@Final
	private SectionCopy[] sections;

	@Unique
	private final AtomicBoolean nitrogenium$counted = new AtomicBoolean();

	@Inject(method = "<init>", at = @At("RETURN"))
	private void nitrogenium$retainSnapshots(ClientLevel world, int x, int y, int z, SectionCopy[] chunks, CallbackInfo ci) {
		SnapshotPool.retain(sections);
		nitrogenium$counted.set(true);
	}

	@Override
	public Object[] nitrogenium$snapshots() {
		return sections;
	}

	@Override
	public boolean nitrogenium$takeRelease() {
		return nitrogenium$counted.compareAndSet(true, false);
	}
}
