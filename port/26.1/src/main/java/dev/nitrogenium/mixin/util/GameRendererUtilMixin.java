package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.nitrogenium.render.light.Lighting;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom FOV, hiding the hand while zoomed, and the world render-scale pass. */
@Mixin(GameRenderer.class)
public abstract class GameRendererUtilMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	/** Render thread only: the three world matrices handed to the built-in shaders without a new array per frame. */
	@Unique
	private static final Matrix4f[] NITROGENIUM$MATRICES = new Matrix4f[3];
	/** What the world is drawn with this frame: the camera's projection with the view bobbing in it. */
	@Unique
	private Matrix4f nitrogenium$projection;

	@Unique
	private static final Matrix4f NITROGENIUM$MODEL_VIEW = new Matrix4f();

	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideHandWhileZoomed(CameraRenderState camera, float partialTicks, Matrix4fc modelView, CallbackInfo ci) {
		if (Zoom.hideHand()) ci.cancel();
	}

	/** Behind the open 3D map nothing of the world can be seen. What the game does besides drawing there goes on. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
	private void nitrogenium$behindMap(GameRenderer renderer, DeltaTracker counter, Operation<Void> original) {
		if (!dev.nitrogenium.far.FarScreen.covers(minecraft)) {
			original.call(renderer, counter);
		} else if (minecraft.level != null) {
			minecraft.level.pollLightUpdates();
			minecraft.level.getChunkSource().getLightEngine().runLightUpdates();
		}
	}

	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void nitrogenium$beginScaledWorld(DeltaTracker tickCounter, CallbackInfo ci) {
		RenderScaler.beginWorld(minecraft);
	}

	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void nitrogenium$endScaledWorld(DeltaTracker tickCounter, CallbackInfo ci) {
		RenderScaler.endWorld(minecraft);
		dev.nitrogenium.egg.Effect.draw(minecraft);
	}

	/** Built-in shaders: every frame is shifted by another part of a pixel; averaged, they have smooth edges. */
	@ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
	private Matrix4f nitrogenium$worldProjection(Matrix4f projection) {
		return nitrogenium$projection = Lighting.jitter(projection);
	}

	/** Built-in shaders: sky and shadows right before the world, beams of light right after it, before the hand. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZLnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V"))
	private void nitrogenium$afterWorld(LevelRenderer renderer, GraphicsResourceAllocator allocator, DeltaTracker counter, boolean outline,
			CameraRenderState camera, Matrix4fc modelView, GpuBufferSlice fog, Vector4f fogColor, boolean thickFog,
			ChunkSectionsToRender sections, Operation<Void> original) {
		boolean light = nitrogenium$projection != null && Lighting.beginWorld(minecraft, new Matrix4f[]{camera.viewRotationMatrix, nitrogenium$projection},
				fogColor);
		if (nitrogenium$projection != null) dev.nitrogenium.far.FarWorld.aim(camera.viewRotationMatrix, nitrogenium$projection);
		// with light the world starts from nothing: the sky comes when the solid blocks are drawn
		original.call(renderer, allocator, counter, outline, camera, modelView, fog, light ? new Vector4f(0f, 0f, 0f, 0f) : fogColor, thickFog, sections);
		if (light) Lighting.worldDone();
		nitrogenium$projection = null;
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = NITROGENIUM$MODEL_VIEW.set(modelView);
		scratch[1] = camera.projectionMatrix;
		scratch[2] = camera.viewRotationMatrix;
		try {
			dev.nitrogenium.render.post.LightOverlay.render(minecraft, scratch);
			dev.nitrogenium.util.map.WaypointMarkers.capture(minecraft, scratch);
		} finally {
			scratch[0] = scratch[1] = scratch[2] = null; // no frame's matrices kept alive
		}
	}
}
