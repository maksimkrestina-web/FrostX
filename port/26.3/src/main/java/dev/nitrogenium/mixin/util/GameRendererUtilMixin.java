package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.nitrogenium.render.light.Lighting;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.Camera;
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
	private void nitrogenium$hideHandWhileZoomed(CameraRenderState camera, net.minecraft.client.renderer.state.level.PlayerRenderState player,
			com.mojang.renderpearl.api.textures.GpuTextureView target, CallbackInfo ci) {
		if (Zoom.hideHand()) ci.cancel();
	}

	/** Behind the open 3D map nothing of the world can be seen. What the game does besides drawing there goes on. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel()V"))
	private void nitrogenium$behindMap(GameRenderer renderer, Operation<Void> original) {
		// the game itself notes in this version which sections to build, for this frame only: it has to have its turn
		if (!dev.nitrogenium.far.FarScreen.covers(minecraft) || !dev.nitrogenium.terrain.Terrain.active()) {
			original.call(renderer);
		} else if (minecraft.level != null) {
			minecraft.level.pollLightUpdates();
			minecraft.level.getChunkSource().getLightEngine().runLightUpdates();
		}
	}

	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void nitrogenium$beginScaledWorld(CallbackInfo ci) {
		RenderScaler.beginWorld(minecraft);
	}

	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void nitrogenium$endScaledWorld(CallbackInfo ci) {
		RenderScaler.endWorld(minecraft);
		dev.nitrogenium.egg.Effect.draw(minecraft);
	}

	/** Built-in shaders: every frame is shifted by another part of a pixel; averaged, they have smooth edges. */
	@ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
	private Matrix4f nitrogenium$worldProjection(Matrix4f projection) {
		return nitrogenium$projection = Lighting.jitter(projection);
	}

	/** Built-in shaders: sky and shadows right before the world, beams of light right after it, before the hand. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V"))
	private void nitrogenium$afterWorld(LevelRenderer renderer, GraphicsResourceAllocator allocator, boolean outline,
			CameraRenderState camera, GpuBufferSlice fog, Vector4f fogColor, boolean thickFog, boolean flag,
			Operation<Void> original) {
		boolean light = nitrogenium$projection != null && Lighting.beginWorld(minecraft, new Matrix4f[]{camera.viewRotationMatrix, nitrogenium$projection},
				fogColor);
		if (nitrogenium$projection != null) dev.nitrogenium.far.FarWorld.aim(camera.viewRotationMatrix, nitrogenium$projection);
		// with light the world starts from nothing: the sky comes when the solid blocks are drawn
		original.call(renderer, allocator, outline, camera, fog, light ? new Vector4f(0f, 0f, 0f, 0f) : fogColor, thickFog, flag);
		if (light) Lighting.worldDone();
		nitrogenium$projection = null;
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = NITROGENIUM$MODEL_VIEW.set(camera.viewRotationMatrix); // 26.3: no separate model-view any more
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
