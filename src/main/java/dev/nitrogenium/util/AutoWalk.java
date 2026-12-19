package dev.nitrogenium.util;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Auto-walk: one key keeps walking forward until it, the forward or the back key is pressed again. */
public final class AutoWalk {
	private static KeyBinding key;
	private static boolean on;

	private AutoWalk() {
	}

	public static void register(KeyBinding.Category category) {
		key = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nitrogenium.auto_walk", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
	}

	public static void onTick(MinecraftClient client) {
		if (key == null) return;
		while (key.wasPressed()) {
			on = !on;
			if (!on) client.options.forwardKey.setPressed(false);
			if (client.inGameHud != null) {
				client.inGameHud.setOverlayMessage(Text.translatable(on ? "nitrogenium.auto_walk.on" : "nitrogenium.auto_walk.off"), false);
			}
		}
		if (!on) return;
		if (client.player == null || client.options.backKey.isPressed()) {
			on = false;
			client.options.forwardKey.setPressed(false);
			return;
		}
		if (client.currentScreen == null) client.options.forwardKey.setPressed(true);
	}
}
