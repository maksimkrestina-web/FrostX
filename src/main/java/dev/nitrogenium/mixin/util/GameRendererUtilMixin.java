package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.ObjectAllocator;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.Zoom;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.joml.Matrix4f;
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
	private MinecraftClient client;

	/** Render thread only: the three world matrices handed to the built-in shaders without a new array per frame. */
	@Unique
	private static final Matrix4f[] NITROGENIUM$MATRICES = new Matrix4f[3];

	@ModifyReturnValue(method = "getFov", at = @At("RETURN"), require = 0)
	private float nitrogenium$zoomFov(float fov) {
		return Zoom.applyToFov(fov);
	}

	@Inject(method = "renderHand", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideHandWhileZoomed(float tickProgress, boolean sleeping, Matrix4f positionMatrix, CallbackInfo ci) {
		if (Zoom.hideHand()) ci.cancel();
	}

	@Inject(method = "renderWorld", at = @At("HEAD"))
	private void nitrogenium$beginScaledWorld(RenderTickCounter tickCounter, CallbackInfo ci) {
		RenderScaler.beginWorld(client);
	}

	@Inject(method = "renderWorld", at = @At("RETURN"))
	private void nitrogenium$endScaledWorld(RenderTickCounter tickCounter, CallbackInfo ci) {
		RenderScaler.endWorld(client);
		dev.nitrogenium.render.post.PostProcessor.endWorld(client);
	}

	/** Built-in shaders: grab depth, matrices and fog color right after the world, before the hand. */
	@WrapOperation(method = "renderWorld", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/WorldRenderer;render(Lnet/minecraft/client/util/ObjectAllocator;Lnet/minecraft/client/render/RenderTickCounter;ZLnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
	private void nitrogenium$afterWorld(WorldRenderer renderer, ObjectAllocator allocator, RenderTickCounter counter, boolean outline,
			Camera camera, Matrix4f m1, Matrix4f m2, Matrix4f m3, GpuBufferSlice fog, Vector4f fogColor, boolean thickFog,
			Operation<Void> original) {
		original.call(renderer, allocator, counter, outline, camera, m1, m2, m3, fog, fogColor, thickFog);
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = m1;
		scratch[1] = m2;
		scratch[2] = m3;
		try {
			dev.nitrogenium.render.post.PostProcessor.afterWorld(client, scratch, fogColor);
			dev.nitrogenium.render.post.LightOverlay.render(client, scratch);
			dev.nitrogenium.util.map.Waypoints.capture(client, scratch);
		} finally {
			scratch[0] = scratch[1] = scratch[2] = null; // no frame's matrices kept alive
		}
	}
}
