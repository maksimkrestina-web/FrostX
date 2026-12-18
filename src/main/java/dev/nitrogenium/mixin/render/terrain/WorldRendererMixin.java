package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.region.RegionRenderer;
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
	/** One copy of the model-view matrix per renderBlockLayers call, shared by every section's uniform value. */
	@Unique
	private static org.joml.Matrix4f nitrogenium$sharedModelView;
	@Unique
	private static Matrix4fc nitrogenium$sharedSource;

	@Inject(method = "renderBlockLayers", at = @At("HEAD"))
	private void nitrogenium$beginDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		nitrogenium$sharedSource = matrix;
		nitrogenium$sharedModelView = new org.joml.Matrix4f(matrix);
		FrameProfiler.begin(FrameProfiler.DRAW);
		FaceCulling.beginFrame(cameraX, cameraY, cameraZ);
		RegionRenderer.beginFrame();
	}

	@Inject(method = "renderBlockLayers", at = @At("RETURN"))
	private void nitrogenium$endDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		RegionRenderer.endCollect();
		nitrogenium$sharedSource = null; // the frame's camera matrix is not kept past this call
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	/**
	 * Vanilla copies the model-view matrix for every visible section (one Matrix4f each, every frame;
	 * the largest allocation site of the render thread in the profile). The copies are only read when
	 * the section uniforms are written at the end of this method, so all sections share one.
	 */
	@Redirect(method = "renderBlockLayers", at = @At(value = "NEW", target = "(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
	private org.joml.Matrix4f nitrogenium$shareModelView(Matrix4fc source) {
		org.joml.Matrix4f shared = nitrogenium$sharedModelView;
		return shared != null && source == nitrogenium$sharedSource ? shared : new org.joml.Matrix4f(source);
	}

	/** Splits each section draw into the ranges that face the camera. */
	@Redirect(method = "renderBlockLayers",
			at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean nitrogenium$cullFaces(List list, Object element) {
		if (RegionRenderer.tryHandle(list, element)) return true;
		return FaceCulling.add(list, element);
	}

	/**
	 * "Don't wait for chunk rebuilds": vanilla's semi-blocking / fully-blocking chunk modes rebuild
	 * nearby sections synchronously on the render thread (tens of ms per section on phones). With
	 * the option on, Nitrogenium treats the mode as threaded so those rebuilds run on worker threads.
	 */
	@Redirect(method = "updateChunks",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"))
	@SuppressWarnings("rawtypes")
	private Object nitrogenium$deferChunkRebuilds(SimpleOption option) {
		Object value = option.getValue();
		if (value instanceof ChunkBuilderMode && NitrogeniumConfig.get().alwaysDeferChunkUpdates) {
			ChunkBuilderMode threaded = nitrogenium$threadedMode();
			if (threaded != null) return threaded;
		}
		return value;
	}

	@Unique
	private static ChunkBuilderMode nitrogenium$threaded;
	@Unique
	private static boolean nitrogenium$threadedResolved;

	@Unique
	private static ChunkBuilderMode nitrogenium$threadedMode() {
		if (!nitrogenium$threadedResolved) {
			nitrogenium$threadedResolved = true;
			try {
				nitrogenium$threaded = ChunkBuilderMode.valueOf("NONE");
			} catch (IllegalArgumentException e) {
				nitrogenium$threaded = null;
			}
		}
		return nitrogenium$threaded;
	}

	@Inject(method = "updateChunks", at = @At("HEAD"))
	private void nitrogenium$beginChunks(Camera camera, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.CHUNKS);
	}

	@Inject(method = "updateChunks", at = @At("RETURN"))
	private void nitrogenium$endChunks(Camera camera, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.CHUNKS);
	}
}
