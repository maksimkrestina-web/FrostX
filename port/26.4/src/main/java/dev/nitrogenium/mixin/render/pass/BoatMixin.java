package dev.nitrogenium.mixin.render.pass;

import dev.nitrogenium.render.pass.CleanMask;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link WaterMaskMixin} that a boat draws. */
@Mixin(LevelRenderer.class)
public abstract class BoatMixin {
	@Inject(method = "executeWaterMask", at = @At("HEAD"))
	private void nitrogenium$boat(CallbackInfo ci) {
		CleanMask.used();
	}
}
