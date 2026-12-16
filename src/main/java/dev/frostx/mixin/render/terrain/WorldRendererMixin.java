package dev.frostx.mixin.render.terrain;

import dev.frostx.config.FrostXConfig;
import dev.frostx.governor.FrameProfiler;
import dev.frostx.render.terrain.FaceCulling;
import dev.frostx.render.region.RegionRenderer;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.ChunkBuilderMode;
import net.minecraft.client.render.WorldRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(WorldRenderer.class)
public abstract class WorldRendererMixin {
	@Inject(method = "renderBlockLayers", at = @At("HEAD"))
	private void frostx$beginDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		FrameProfiler.begin(FrameProfiler.DRAW);
		FaceCulling.beginFrame(cameraX, cameraY, cameraZ);
		RegionRenderer.beginFrame();
	}

	@Inject(method = "renderBlockLayers", at = @At("RETURN"))
	private void frostx$endDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		RegionRenderer.endCollect();
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	/** Splits each section draw into the ranges that face the camera. */
	@Redirect(method = "renderBlockLayers",
			at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean frostx$cullFaces(List list, Object element) {
		if (RegionRenderer.tryHandle(list, element)) return true;
		return FaceCulling.add(list, element);
	}

	/**
	 * "Don't wait for chunk rebuilds": vanilla's semi-blocking / fully-blocking chunk modes rebuild
	 * nearby sections synchronously on the render thread (tens of ms per section on phones). With
	 * the option on, FrostX treats the mode as threaded so those rebuilds run on worker threads.
	 */
	@Redirect(method = "updateChunks",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"))
	@SuppressWarnings("rawtypes")
	private Object frostx$deferChunkRebuilds(SimpleOption option) {
		Object value = option.getValue();
		if (value instanceof ChunkBuilderMode && FrostXConfig.get().alwaysDeferChunkUpdates) {
			ChunkBuilderMode threaded = frostx$threadedMode();
			if (threaded != null) return threaded;
		}
		return value;
	}

	@Unique
	private static ChunkBuilderMode frostx$threaded;
	@Unique
	private static boolean frostx$threadedResolved;

	@Unique
	private static ChunkBuilderMode frostx$threadedMode() {
		if (!frostx$threadedResolved) {
			frostx$threadedResolved = true;
			try {
				frostx$threaded = ChunkBuilderMode.valueOf("NONE");
			} catch (IllegalArgumentException e) {
				frostx$threaded = null;
			}
		}
		return frostx$threaded;
	}

	@Inject(method = "updateChunks", at = @At("HEAD"))
	private void frostx$beginChunks(Camera camera, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.CHUNKS);
	}

	@Inject(method = "updateChunks", at = @At("RETURN"))
	private void frostx$endChunks(Camera camera, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.CHUNKS);
	}
}
