package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;

/** Keeps the player sprinting while walking forward, so the sprint button never has to be held. */
public final class AutoSprint {
	private AutoSprint() {
	}

	public static void onTick(MinecraftClient client) {
		ClientPlayerEntity p = client.player;
		if (p == null || !NitrogeniumConfig.get().autoSprint || client.currentScreen != null) return;
		boolean canRun = p.getHungerManager().getFoodLevel() > 6 || p.getAbilities().allowFlying;
		if (client.options.forwardKey.isPressed() && canRun && !p.isSneaking() && !p.isUsingItem()
				&& !p.horizontalCollision && !p.isSprinting()) {
			p.setSprinting(true);
		}
	}
}
