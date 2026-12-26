package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Shifts the camera by a part of a pixel, another one every frame: averaged, the frames have smooth edges. */
@Mixin(GameRenderer.class)
public abstract class TaaJitterMixin {
	@ModifyReturnValue(method = "getProjectionMatrix", at = @At("RETURN"))
	private Matrix4f nitrogenium$jitter(Matrix4f m) {
		return Lighting.jitter(m);
	}

	/** The far world reaches behind what the game thinks is the end. */
	@ModifyReturnValue(method = "getDepthFar", at = @At("RETURN"))
	private float nitrogenium$far(float usual) {
		return FarWorld.on() ? Math.max(usual, FarWorld.reach(usual) * 1.5f + 512f) : usual;
	}

	@Inject(method = "renderItemInHand", at = @At("HEAD"))
	private void nitrogenium$handStart(Camera camera, float tickProgress, Matrix4f positionMatrix, CallbackInfo ci) {
		Lighting.inHand = true;
	}

	@Inject(method = "renderItemInHand", at = @At("RETURN"))
	private void nitrogenium$handEnd(Camera camera, float tickProgress, Matrix4f positionMatrix, CallbackInfo ci) {
		Lighting.inHand = false;
	}
}
