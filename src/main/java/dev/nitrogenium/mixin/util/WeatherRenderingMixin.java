package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hide rain and snow: skips drawing the precipitation sheets (sounds and sky darkening stay). */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherRenderingMixin {
	@Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideWeather(MultiBufferSource vertexConsumers, Vec3 cameraPos,
			WeatherRenderState state, CallbackInfo ci) {
		if (NitrogeniumConfig.get().hideWeather) ci.cancel();
	}
}
