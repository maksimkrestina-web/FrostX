package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.scale.RenderScaler;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hide rain and snow (sounds and sky darkening stay), and glowing outlines under render scale. */
@Mixin(LevelRenderer.class)
public abstract class WeatherRenderingMixin {
	@Inject(method = "renderSnowAndRain", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideWeather(LightTexture light, float tickDelta, double x, double y, double z, CallbackInfo ci) {
		if (NitrogeniumConfig.get().hideWeather) ci.cancel();
	}

	/**
	 * 1.21.1 draws glowing outlines into a window-sized target with the world's viewport; with the world
	 * at a lower resolution they would land in a corner of the screen, so they are skipped then.
	 */
	@Inject(method = "shouldShowEntityOutlines", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$noScaledOutlines(CallbackInfoReturnable<Boolean> cir) {
		if (RenderScaler.wantedScale() < 0.999) cir.setReturnValue(false);
	}
}
