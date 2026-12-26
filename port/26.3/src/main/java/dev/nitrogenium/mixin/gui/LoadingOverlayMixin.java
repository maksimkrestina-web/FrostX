package dev.nitrogenium.mixin.gui;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The loading screen: the dark of the style instead of red, and a bar in its colour. */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
	@ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
	private int nitrogenium$ground(int color) {
		return Theme.title() ? 0xff000000 | Theme.base() : color;
	}

	@ModifyArg(method = "extractProgressBar", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"), index = 4)
	private int nitrogenium$bar(int color) {
		return Theme.title() ? color & 0xff000000 | Theme.accent() : color;
	}
}
