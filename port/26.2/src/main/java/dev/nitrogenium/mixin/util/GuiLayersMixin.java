package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.AreaList;
import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Layering of GUI elements: "does anything lie under this?" answered by {@link AreaList}. */
@Mixin(GuiRenderState.class)
public abstract class GuiLayersMixin {
	@Inject(method = "hasIntersection", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$fastIntersection(ScreenRectangle area, List<?> elements, CallbackInfoReturnable<Boolean> cir) {
		if (elements instanceof AreaList<?> list) cir.setReturnValue(list.intersects(area));
	}
}
