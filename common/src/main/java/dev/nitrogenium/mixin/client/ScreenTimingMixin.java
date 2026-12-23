package dev.nitrogenium.mixin.client;

import dev.nitrogenium.governor.FrameSections;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells an open screen from the rest of the interface: before 26.1 the game marks only both together. */
@Mixin(Screen.class)
public abstract class ScreenTimingMixin {
	@Inject(method = "renderWithTooltipAndSubtitles", at = @At("HEAD"), require = 0)
	private void nitrogenium$screenStart(CallbackInfo ci) {
		FrameSections.enter("screen");
	}

	@Inject(method = "renderWithTooltipAndSubtitles", at = @At("RETURN"), require = 0)
	private void nitrogenium$screenEnd(CallbackInfo ci) {
		FrameSections.leave();
	}
}
