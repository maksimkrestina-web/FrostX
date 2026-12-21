package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.Taa;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TAA jitter. Minecraft 26.1 copies the world projection into {@link CameraRenderState} once per frame;
 * the held item builds its own projection from the HUD FOV, so it never jitters.
 */
@Mixin(Camera.class)
public abstract class TaaJitterMixin {
	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void nitrogenium$jitter(CameraRenderState state, net.minecraft.client.DeltaTracker deltaTracker, CallbackInfo ci) {
		if (state.projectionMatrix != null) state.projectionMatrix = Taa.jitter(state.projectionMatrix);
	}
}
