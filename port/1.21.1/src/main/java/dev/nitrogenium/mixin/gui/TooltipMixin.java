package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The box around the text at the mouse: this version draws it out of rectangles, not out of pictures. */
@Mixin(TooltipRenderUtil.class)
public abstract class TooltipMixin {
	@Inject(method = "renderTooltipBackground", at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$box(GuiGraphics g, int x, int y, int w, int h, int z, CallbackInfo ci) {
		if (!Theme.menus()) return;
		g.pose().pushPose();
		g.pose().translate(0f, 0f, z);
		CryoTheme.glass(g, x - 4, y - 4, w + 8, h + 8, 0xf2000000 | Theme.base(), 0xc8000000 | Theme.accent());
		g.pose().popPose();
		ci.cancel();
	}
}
