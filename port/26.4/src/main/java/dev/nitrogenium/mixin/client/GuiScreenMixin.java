package dev.nitrogenium.mixin.client;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.ScreenRedirect;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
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
		if (screen instanceof VideoSettingsScreen video && !ScreenRedirect.consumeBypass()
				&& NitrogeniumConfig.get().replaceVideoSettings) {
			Screen parent = ((GameOptionsScreenAccessor) video).nitrogenium$getParent();
			return new NitrogeniumOptionsScreen(parent);
		}
		return screen;
	}
}
