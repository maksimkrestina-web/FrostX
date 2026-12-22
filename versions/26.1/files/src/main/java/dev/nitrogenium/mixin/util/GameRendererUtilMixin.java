package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.Zoom;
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
	private void nitrogenium$hideHandWhileZoomed(CameraRenderState camera, float partialTicks, Matrix4fc modelView, CallbackInfo ci) {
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
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZLnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;)V"))
	private void nitrogenium$afterWorld(LevelRenderer renderer, GraphicsResourceAllocator allocator, DeltaTracker counter, boolean outline,
			CameraRenderState camera, Matrix4fc modelView, GpuBufferSlice fog, Vector4f fogColor, boolean thickFog,
			ChunkSectionsToRender sections, Operation<Void> original) {
		original.call(renderer, allocator, counter, outline, camera, modelView, fog, fogColor, thickFog, sections);
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = NITROGENIUM$MODEL_VIEW.set(modelView);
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
