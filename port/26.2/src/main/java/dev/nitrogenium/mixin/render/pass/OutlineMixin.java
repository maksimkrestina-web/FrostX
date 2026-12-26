package dev.nitrogenium.mixin.render.pass;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The outlines of glowing mobs are drawn into a picture of their own, which is laid over the screen in the end. The game
 * clears it and lays it over in every frame, also when nothing glows: work for every pixel of the screen, twice.
 */
@Mixin(LevelRenderer.class)
public abstract class OutlineMixin {
	/** The mark is set anew for every frame, and after this place it only decides about the clearing and the laying over. */
	@Inject(method = "addMainPass", at = @At("HEAD"))
	private void nitrogenium$look(FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame features, GpuBufferSlice fog, LevelRenderState state, ProfilerFiller profiler,
			ChunkSectionsToRender chunks, CallbackInfo ci) {
		if (!features.hasAnyOutline()) state.shouldShowEntityOutlines = false;
	}
}
