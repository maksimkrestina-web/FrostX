package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Hide weather". Minecraft 26.3 draws rain and snow with render / renderOit inside the main pass. */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherRenderingMixin {
	@Inject(method = {"render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", "renderOit"},
			at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$hideWeather(CallbackInfo ci) {
		if (NitrogeniumConfig.get().hideWeather) ci.cancel();
	}
}
