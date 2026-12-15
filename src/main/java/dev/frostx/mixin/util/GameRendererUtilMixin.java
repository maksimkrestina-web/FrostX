package dev.frostx.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.frostx.render.scale.RenderScaler;
import dev.frostx.util.Zoom;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom FOV, hiding the hand while zoomed, and the world render-scale pass. */
@Mixin(GameRenderer.class)
public abstract class GameRendererUtilMixin {
	@Shadow
	@Final
	private MinecraftClient client;

	@ModifyReturnValue(method = "getFov", at = @At("RETURN"))
	private float frostx$zoomFov(float fov) {
		return Zoom.applyToFov(fov);
	}

	@Inject(method = "renderHand", at = @At("HEAD"), cancellable = true)
	private void frostx$hideHandWhileZoomed(float tickProgress, boolean sleeping, Matrix4f positionMatrix, CallbackInfo ci) {
		if (Zoom.hideHand()) ci.cancel();
	}

	@Inject(method = "renderWorld", at = @At("HEAD"))
	private void frostx$beginScaledWorld(RenderTickCounter tickCounter, CallbackInfo ci) {
		RenderScaler.beginWorld(client);
	}

	@Inject(method = "renderWorld", at = @At("RETURN"))
	private void frostx$endScaledWorld(RenderTickCounter tickCounter, CallbackInfo ci) {
		RenderScaler.endWorld(client);
	}
}
