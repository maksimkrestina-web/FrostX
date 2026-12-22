package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.ScreenshotGallery;
import net.minecraft.client.Screenshot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the gallery copy that a screenshot is being saved, whichever way it was started. */
@Mixin(Screenshot.class)
public abstract class ScreenshotMixin {
	@Inject(method = "grab*", at = @At("HEAD"))
	private static void nitrogenium$grab(CallbackInfo ci) {
		ScreenshotGallery.onGrab();
	}
}
