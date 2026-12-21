package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WeatherRendering;
import net.minecraft.client.render.state.WeatherRenderState;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hide rain and snow: skips drawing the precipitation sheets (sounds and sky darkening stay). */
@Mixin(WeatherRendering.class)
public abstract class WeatherRenderingMixin {
	@Inject(method = "renderPrecipitation", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideWeather(VertexConsumerProvider vertexConsumers, Vec3d cameraPos,
			WeatherRenderState state, CallbackInfo ci) {
		if (NitrogeniumConfig.get().hideWeather) ci.cancel();
	}
}
