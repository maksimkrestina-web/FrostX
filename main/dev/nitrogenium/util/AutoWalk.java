package dev.nitrogenium.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Auto-walk: one key keeps walking forward until it, the forward or the back key is pressed again. */
public final class AutoWalk {
	private static KeyMapping key;
	private static boolean on;

	private AutoWalk() {
	}

	public static void register(KeyMapping.Category category) {
		key = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nitrogenium.auto_walk", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
	}

	public static void onTick(Minecraft client) {
		if (key == null) return;
		while (key.consumeClick()) {
			on = !on;
			if (!on) client.options.keyUp.setDown(false);
			if (client.gui != null) {
				client.gui.setOverlayMessage(Component.translatable(on ? "nitrogenium.auto_walk.on" : "nitrogenium.auto_walk.off"), false);
			}
		}
		if (!on) return;
		if (client.player == null || client.options.keyDown.isDown()) {
			on = false;
			client.options.keyUp.setDown(false);
			return;
		}
		if (client.screen == null) client.options.keyUp.setDown(true);
	}
}
