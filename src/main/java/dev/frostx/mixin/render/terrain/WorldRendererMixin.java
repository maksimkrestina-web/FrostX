package dev.frostx.mixin.render.terrain;

import dev.frostx.governor.FrameProfiler;
import dev.frostx.render.terrain.FaceCulling;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.WorldRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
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
	}

	@Inject(method = "renderBlockLayers", at = @At("RETURN"))
	private void frostx$endDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	/** Splits each section draw into the ranges that face the camera. */
	@Redirect(method = "renderBlockLayers",
			at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean frostx$cullFaces(List list, Object element) {
		return FaceCulling.add(list, element);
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
