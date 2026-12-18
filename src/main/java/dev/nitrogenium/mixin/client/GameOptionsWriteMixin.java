package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.PerformanceGovernor;
import net.minecraft.client.option.GameOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * options.txt always gets the player's own particle and entity-distance values, never the ones the
 * frame-time governor lowered for the moment (vanilla writes the file on many occasions: key binds,
 * resource packs, fullscreen...).
 */
@Mixin(GameOptions.class)
public abstract class GameOptionsWriteMixin {
	@Inject(method = "write()V", at = @At("HEAD"))
	private void nitrogenium$writeUserValues(CallbackInfo ci) {
		PerformanceGovernor.get().beforeOptionsWrite((GameOptions) (Object) this);
	}

	@Inject(method = "write()V", at = @At("RETURN"))
	private void nitrogenium$reapplyGovernor(CallbackInfo ci) {
		PerformanceGovernor.get().afterOptionsWrite((GameOptions) (Object) this);
	}
}
