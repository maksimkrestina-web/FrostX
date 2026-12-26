package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Surfaces and letters the game draws in code, in the colours of the style. */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsMixin {
	@Shadow
	public abstract void fill(int x0, int y0, int x1, int y1, int color);

	@ModifyVariable(method = "fill(IIIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 4)
	private int nitrogenium$surface(int color) {
		return Theme.surface(color);
	}

	@ModifyVariable(method = "fillGradient(IIIIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 4)
	private int nitrogenium$upper(int color) {
		return Theme.surface(color);
	}

	@ModifyVariable(method = "fillGradient(IIIIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 5)
	private int nitrogenium$lower(int color) {
		return Theme.surface(color);
	}

	/** A thin line of light to the left of every line of the chat. */
	@Inject(method = "fill(IIIII)V", at = @At("RETURN"))
	private void nitrogenium$chatLine(int x0, int y0, int x1, int y1, int color, CallbackInfo ci) {
		if (Theme.inChat && x0 == -4 && x1 > 20 && Theme.chat()) fill(-4, y0, -3, y1, Math.min(255, (color >>> 24) * 9 / 5) << 24 | Theme.accent());
	}

	@ModifyVariable(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private int nitrogenium$letters(int color, Font font, FormattedCharSequence text, int x, int y, int same, boolean shadow) {
		return Theme.text(color, shadow);
	}

	@ModifyVariable(method = "drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private int nitrogenium$plainLetters(int color, Font font, String text, int x, int y, int same, boolean shadow) {
		return Theme.text(color, shadow);
	}
}
