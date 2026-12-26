package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The chosen line of a list. */
@Mixin(AbstractSelectionList.class)
public abstract class SelectionListMixin {
	@Inject(method = "renderSelection", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$chosen(GuiGraphics g, int y, int wide, int high, int color, int inside, CallbackInfo ci) {
		if (!Theme.menus()) return;
		AbstractWidget list = (AbstractWidget) (Object) this;
		CryoTheme.glass(g, list.getX() + (list.getWidth() - wide) / 2, y - 2, wide, high + 4, 0x38000000 | Theme.accent(), (color == -1 ? 0xff000000 : 0x90000000) | Theme.bright());
		ci.cancel();
	}
}
