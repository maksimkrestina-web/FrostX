package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's sky steps aside for the one of the built-in shaders. */
@Mixin(SkyRenderer.class)
public abstract class SkyMixin {
	@Inject(method = "render", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$ownSky(CallbackInfo ci) {
		if (Lighting.drawing()) ci.cancel();
	}
}
