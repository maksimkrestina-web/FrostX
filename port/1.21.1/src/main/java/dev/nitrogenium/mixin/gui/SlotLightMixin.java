package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The slot under the mouse: this version draws it out of a rectangle, not out of pictures. */
@Mixin(AbstractContainerScreen.class)
public abstract class SlotLightMixin {
	@Inject(method = "renderSlotHighlight", at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$light(GuiGraphics g, int x, int y, int z, CallbackInfo ci) {
		if (!Theme.windows()) return;
		int inside = 0x48000000 | Theme.accent(), line = 0xd8000000 | Theme.bright();
		RenderType over = RenderType.guiOverlay();
		g.fillGradient(over, x, y, x + 16, y + 16, inside, inside, z);
		g.fillGradient(over, x - 1, y - 1, x + 17, y, line, line, z);
		g.fillGradient(over, x - 1, y + 16, x + 17, y + 17, line, line, z);
		g.fillGradient(over, x - 1, y, x, y + 16, line, line, z);
		g.fillGradient(over, x + 16, y, x + 17, y + 16, line, line, z);
		ci.cancel();
	}
}
