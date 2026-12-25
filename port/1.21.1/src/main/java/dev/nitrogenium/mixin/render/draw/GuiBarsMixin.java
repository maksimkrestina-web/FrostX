package dev.nitrogenium.mixin.render.draw;

import dev.nitrogenium.render.draw.Sprites;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Between these two moments pictures from the same texture are drawn together: see {@link Sprites}. */
@Mixin(Gui.class)
public abstract class GuiBarsMixin {
	@Inject(method = "renderHotbarAndDecorations", at = @At("HEAD"))
	private void nitrogenium$begin(CallbackInfo ci) {
		Sprites.begin();
	}

	@Inject(method = "renderHotbarAndDecorations", at = @At("RETURN"))
	private void nitrogenium$end(CallbackInfo ci) {
		Sprites.end();
	}
}
