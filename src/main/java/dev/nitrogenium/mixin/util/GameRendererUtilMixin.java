package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.Zoom;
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

	@Unique
	private static final Matrix4f NITROGENIUM$MODEL_VIEW = new Matrix4f();

	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideHandWhileZoomed(CameraRenderState camera, net.minecraft.client.renderer.state.level.PlayerRenderState player,
			com.mojang.renderpearl.api.textures.GpuTextureView target, CallbackInfo ci) {
		if (Zoom.hideHand()) ci.cancel();
	}

	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void nitrogenium$beginScaledWorld(DeltaTracker tickCounter, CallbackInfo ci) {
		RenderScaler.beginWorld(minecraft);
	}

	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void nitrogenium$endScaledWorld(DeltaTracker tickCounter, CallbackInfo ci) {
		RenderScaler.endWorld(minecraft);
		dev.nitrogenium.render.post.PostProcessor.endWorld(minecraft);
	}

	/** Built-in shaders: grab depth, matrices and fog color right after the world, before the hand. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V"))
	private void nitrogenium$afterWorld(LevelRenderer renderer, GraphicsResourceAllocator allocator, boolean outline,
			CameraRenderState camera, GpuBufferSlice fog, Vector4f fogColor, boolean thickFog, boolean flag,
			Operation<Void> original) {
		original.call(renderer, allocator, outline, camera, fog, fogColor, thickFog, flag);
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = NITROGENIUM$MODEL_VIEW.set(camera.viewRotationMatrix); // 26.3: no separate model-view any more
		scratch[1] = camera.projectionMatrix;
		scratch[2] = camera.viewRotationMatrix;
		try {
			dev.nitrogenium.render.post.PostProcessor.afterWorld(minecraft, scratch, fogColor);
			dev.nitrogenium.render.post.LightOverlay.render(minecraft, scratch);
			dev.nitrogenium.util.map.Waypoints.capture(minecraft, scratch);
		} finally {
			scratch[0] = scratch[1] = scratch[2] = null; // no frame's matrices kept alive
		}
	}
}
