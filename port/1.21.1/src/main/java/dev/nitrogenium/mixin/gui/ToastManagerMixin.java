package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes in the corner are drawn over any screen: their letters follow their own surface. */
@Mixin(ToastComponent.class)
public abstract class ToastManagerMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void nitrogenium$begin(GuiGraphics g, CallbackInfo ci) {
		Theme.inToasts = true;
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void nitrogenium$end(GuiGraphics g, CallbackInfo ci) {
		Theme.inToasts = false;
	}
}
