package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With the panel of effects there is no need for the icons in the corner, which tell less. */
@Mixin(Hud.class)
public abstract class EffectIconsMixin {
	@Inject(method = "extractEffects", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$panelInstead(CallbackInfo ci) {
		if (NitrogeniumConfig.get().effectsHud) ci.cancel();
	}
}
