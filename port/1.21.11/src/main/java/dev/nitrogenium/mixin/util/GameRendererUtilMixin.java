package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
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
	private Minecraft minecraft;

	/** Render thread only: the three world matrices handed to the built-in shaders without a new array per frame. */
	@Unique
	private static final Matrix4f[] NITROGENIUM$MATRICES = new Matrix4f[3];
	@Unique
	private static final Vector4f NITROGENIUM$NOTHING = new Vector4f(0f, 0f, 0f, 0f);

	@ModifyReturnValue(method = "getFov", at = @At("RETURN"), require = 0)
	private float nitrogenium$zoomFov(float fov) {
		return dev.nitrogenium.film.Film.camera() != null ? minecraft.options.fov().get() : Zoom.applyToFov(fov);
	}

	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideHandWhileZoomed(float tickProgress, boolean sleeping, Matrix4f positionMatrix, CallbackInfo ci) {
		if (Zoom.hideHand()) ci.cancel();
	}

	/** A film: the camera takes its place, and the world goes into another picture than the window. */
	@Inject(method = "render", at = @At("HEAD"))
	private void nitrogenium$film(DeltaTracker counter, boolean world, CallbackInfo ci) {
		dev.nitrogenium.film.Film.before(minecraft);
	}

	/** Behind the open 3D map nothing of the world can be seen. What the game does besides drawing there goes on. */
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V"))
	private void nitrogenium$behindMap(GameRenderer renderer, DeltaTracker counter, Operation<Void> original) {
		if (!dev.nitrogenium.far.FarScreen.covers(minecraft) && !dev.nitrogenium.film.Film.skips()) {
			original.call(renderer, counter);
			dev.nitrogenium.film.Film.after(minecraft);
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

	/** Built-in shaders: sky and shadows right before the world, beams of light right after it, before the hand. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V"))
	private void nitrogenium$afterWorld(LevelRenderer renderer, GraphicsResourceAllocator allocator, DeltaTracker counter, boolean outline,
			Camera camera, Matrix4f m1, Matrix4f m2, Matrix4f m3, GpuBufferSlice fog, Vector4f fogColor, boolean thickFog,
			Operation<Void> original) {
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = m1;
		scratch[1] = m2;
		scratch[2] = m3;
		try {
			// with light the world starts from nothing: the sky comes when the solid blocks are drawn
			boolean light = dev.nitrogenium.render.light.Lighting.beginWorld(minecraft, scratch, fogColor);
			original.call(renderer, allocator, counter, outline, camera, m1, m2, m3, fog, light ? NITROGENIUM$NOTHING : fogColor, thickFog);
			dev.nitrogenium.render.light.Lighting.worldDone();
			dev.nitrogenium.render.post.LightOverlay.render(minecraft, scratch);
			dev.nitrogenium.util.map.WaypointMarkers.capture(minecraft, scratch);
		} finally {
			scratch[0] = scratch[1] = scratch[2] = null; // no frame's matrices kept alive
		}
	}
}
