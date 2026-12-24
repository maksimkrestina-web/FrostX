package dev.nitrogenium.gui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Mod Menu "Configure" button. Only loaded when Mod Menu is installed. */
public final class NitrogeniumModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return NitrogeniumOptionsScreen::new;
	}
}
