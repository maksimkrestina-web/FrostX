package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes in the corner are drawn over any screen: their letters follow their own surface. */
@Mixin(ToastManager.class)
public abstract class ToastManagerMixin {
	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void nitrogenium$begin(GuiGraphicsExtractor g, CallbackInfo ci) {
		Theme.inToasts = true;
	}

	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void nitrogenium$end(GuiGraphicsExtractor g, CallbackInfo ci) {
		Theme.inToasts = false;
	}
}
