package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.joml.Vector4f;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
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

	/** Render thread only: the two world matrices handed to the built-in shaders without a new array per frame. */
	@Unique
	private static final Matrix4f[] NITROGENIUM$MATRICES = new Matrix4f[2];
	@Unique
	private static final Vector4f NITROGENIUM$FOG = new Vector4f();

	@ModifyReturnValue(method = "getFov", at = @At("RETURN"), require = 0)
	private double nitrogenium$zoomFov(double fov) {
		return Zoom.applyToFov((float) fov);
	}

	@Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideHandWhileZoomed(Camera camera, float tickProgress, Matrix4f positionMatrix, CallbackInfo ci) {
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

	/** Built-in shaders: sky and shadows right before the world, beams of light right after it, before the hand. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
	private void nitrogenium$afterWorld(LevelRenderer renderer, DeltaTracker counter, boolean outline, Camera camera,
			GameRenderer self, LightTexture light, Matrix4f view, Matrix4f projection, Operation<Void> original) {
		Matrix4f[] scratch = NITROGENIUM$MATRICES;
		scratch[0] = view;
		scratch[1] = projection;
		// the colour the game gave the air in the last frame; it works out this one's while it draws
		NITROGENIUM$FOG.set(FogRenderer.fogRed, FogRenderer.fogGreen, FogRenderer.fogBlue, 1.0f);
		try {
			dev.nitrogenium.render.light.Lighting.beginWorld(minecraft, scratch, NITROGENIUM$FOG);
			original.call(renderer, counter, outline, camera, self, light, view, projection);
			dev.nitrogenium.render.light.Lighting.worldDone();
			dev.nitrogenium.render.post.LightOverlay.render(minecraft, scratch);
			dev.nitrogenium.util.map.WaypointMarkers.capture(minecraft, scratch);
		} finally {
			scratch[0] = scratch[1] = null; // no frame's matrices kept alive
		}
	}
}
