package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Runs whenever one walks forward: holds the game's own key, so hunger, water, sneaking and riding follow the rules of the game and
 * a server sees nothing but an ordinary run.
 */
public final class AutoSprint {
	private static boolean holds;

	private AutoSprint() {
	}

	public static void onTick(Minecraft client) {
		KeyMapping sprint = client.options.keySprint;
		if (client.player != null && NitrogeniumConfig.get().autoSprint && Ui.noScreen(client) && client.options.keyUp.isDown()) {
			if (sprint.isDown()) return;
			sprint.setDown(true); // if the key is one that stays pressed, once is enough
			holds = true;
		} else if (holds) {
			holds = false;
			// a key that stays pressed is let go by a second press
			if (sprint.isDown()) sprint.setDown(client.options.toggleSprint().get());
		}
	}
}
