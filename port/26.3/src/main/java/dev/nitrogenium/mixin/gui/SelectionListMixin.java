package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The chosen line of a list. */
@Mixin(AbstractSelectionList.class)
public abstract class SelectionListMixin {
	@Inject(method = "extractSelection", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$chosen(GuiGraphicsExtractor g, AbstractSelectionList.Entry<?> entry, int color, CallbackInfo ci) {
		if (!Theme.menus()) return;
		CryoTheme.glass(g, entry.getX(), entry.getY(), entry.getWidth(), entry.getHeight(), 0x38000000 | Theme.accent(), (color == -1 ? 0xff000000 : 0x90000000) | Theme.bright());
		ci.cancel();
	}
}
