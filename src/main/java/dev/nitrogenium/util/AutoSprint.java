package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * Keeps the player sprinting while walking forward, so the sprint button never has to be held. It
 * holds the game's own sprint key: hunger, blindness, sneaking, water and riding follow the game's
 * rules, and servers see an ordinary sprint.
 */
public final class AutoSprint {
	private AutoSprint() {
	}

	private static boolean holding;

	public static void onTick(Minecraft client) {
		boolean want = client.player != null && NitrogeniumConfig.get().autoSprint && Ui.noScreen(client) && client.options.keyUp.isDown();
		KeyMapping sprint = client.options.keySprint;
		if (want) {
			if (!sprint.isDown()) {
				sprint.setDown(true); // with "sprint: toggle" one press switches it on
				holding = true;
			}
		} else if (holding) {
			holding = false;
			if (sprint.isDown()) sprint.setDown(client.options.toggleSprint().get()); // toggle: a second press switches it off
		}
	}
}
