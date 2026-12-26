package dev.nitrogenium.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The line one writes in. */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
	@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"))
	private void nitrogenium$field(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color, Operation<Void> original) {
		if (!Theme.chat()) {
			original.call(g, x0, y0, x1, y1, color);
			return;
		}
		CryoTheme.glass(g, x0, y0 - 1, x1 - x0, y1 - y0 + 2, 0xe0000000 | Theme.base(), 0xc0000000 | Theme.accent());
	}
}
