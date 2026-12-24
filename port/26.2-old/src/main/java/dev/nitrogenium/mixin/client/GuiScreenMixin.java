package dev.nitrogenium.mixin.client;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.ScreenRedirect;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.gui.Gui;

/** Minecraft 26.2 moved {@code setScreen} from {@code Minecraft} to {@code Gui}. */
@Mixin(Gui.class)
public abstract class GuiScreenMixin {
	/**
	 * Every path that opens vanilla Video Settings (options menu, pause menu, Mod Menu, other mods)
	 * goes through setScreen, so swapping the screen here covers all of them.
	 */
	@ModifyVariable(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"), argsOnly = true)
	private Screen nitrogenium$redirectVideoSettings(Screen screen) {
		Minecraft self = Minecraft.getInstance();
		if (screen instanceof OptionsSubScreen) {
			// Show the user's real values in any options screen, never governor-lowered ones.
			PerformanceGovernor.get().restoreBaseline(self);
		}
		if (screen instanceof VideoSettingsScreen video && !ScreenRedirect.consumeBypass()
				&& NitrogeniumConfig.get().replaceVideoSettings) {
			Screen parent = ((GameOptionsScreenAccessor) video).nitrogenium$getParent();
			return new NitrogeniumOptionsScreen(parent);
		}
		return screen;
	}
}
