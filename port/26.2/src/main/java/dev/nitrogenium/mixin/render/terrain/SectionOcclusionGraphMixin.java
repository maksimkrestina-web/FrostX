package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.terrain.GameGraph;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The engine finds out itself what can be seen. The game's search only notes which chunks come and go, in case it has to take over. */
@Mixin(SectionOcclusionGraph.class)
public abstract class SectionOcclusionGraphMixin implements GameGraph {
	@Shadow
	private @Nullable ViewArea viewArea;
	@Shadow
	@Final
	private LongOpenHashSet emptySections;
	@Shadow
	@Final
	private LongOpenHashSet loadedChunks;

	@Shadow
	public abstract void waitAndReset(@Nullable ViewArea area);

	@Inject(method = "update", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$idle(CameraRenderState camera, int fov, ChunkLoadingRenderState chunks, CallbackInfo ci) {
		if (viewArea != null) return;
		loadedChunks.addAll(chunks.addedLoadedChunks);
		loadedChunks.removeAll(chunks.removedLoadedChunks);
		emptySections.addAll(chunks.addedEmptySections);
		emptySections.removeAll(chunks.removedEmptySections);
		ci.cancel();
	}

	/** The game looks for sections no further down than sideways, see {@link OctreeMixin}. With the far world it goes to the ground. */
	@ModifyExpressionValue(method = "getRelativeFrom", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;abs(I)I"))
	private int nitrogenium$down(int sections) {
		return FarWorld.wanted() ? 0 : sections;
	}

	@Override
	public void nitrogenium$sleep() {
		LongOpenHashSet empty = emptySections.clone(), loaded = loadedChunks.clone();
		waitAndReset(null);
		emptySections.addAll(empty);
		loadedChunks.addAll(loaded);
	}
}
