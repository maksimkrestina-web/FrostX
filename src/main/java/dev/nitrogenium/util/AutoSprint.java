package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/** Keeps the player sprinting while walking forward, so the sprint button never has to be held. */
public final class AutoSprint {
	private AutoSprint() {
	}

	public static void onTick(Minecraft client) {
		LocalPlayer p = client.player;
		if (p == null || !NitrogeniumConfig.get().autoSprint || client.gui.screen() != null) return;
		boolean canRun = p.getFoodData().getFoodLevel() > 6 || p.getAbilities().mayfly;
		if (client.options.keyUp.isDown() && canRun && !p.isShiftKeyDown() && !p.isUsingItem()
				&& !p.horizontalCollision && !p.isSprinting()) {
			p.setSprinting(true);
		}
	}
}
