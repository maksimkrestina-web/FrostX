package dev.frostx.util;

import dev.frostx.config.FrostXConfig;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

/** Key bindings and per-frame state of the quality-of-life utilities. */
public final class Utilities {
	private static KeyBinding zoomKey;
	private static KeyBinding freelookKey;
	private static KeyBinding fullbrightKey;
	private static KeyBinding infoHudKey;
	private static KeyBinding hideWeatherKey;
	private static boolean zoomToggled;
	private static boolean freelookToggled;

	private Utilities() {
	}

	public static void registerKeys(KeyBinding.Category category) {
		zoomKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.zoom", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, category));
		freelookKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.freelook", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, category));
		fullbrightKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.fullbright", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		infoHudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.info_hud", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		hideWeatherKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.hide_weather", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
	}

	public static KeyBinding zoomKey() {
		return zoomKey;
	}

	public static KeyBinding freelookKey() {
		return freelookKey;
	}

	/** Client tick: toggles. */
	public static void onTick(MinecraftClient client) {
		FrostXConfig cfg = FrostXConfig.get();
		while (zoomKey.wasPressed()) {
			if (cfg.zoomToggle) zoomToggled = !zoomToggled;
		}
		while (freelookKey.wasPressed()) {
			if (cfg.freelookToggle) freelookToggled = !freelookToggled;
		}
		while (fullbrightKey.wasPressed()) {
			cfg.fullbright = !cfg.fullbright;
			announce(client, "frostx.option.fullbright", cfg.fullbright);
			FrostXConfig.save();
		}
		while (infoHudKey.wasPressed()) {
			cfg.infoHud = !cfg.infoHud;
			FrostXConfig.save();
		}
		while (hideWeatherKey.wasPressed()) {
			cfg.hideWeather = !cfg.hideWeather;
			announce(client, "frostx.option.hide_weather", cfg.hideWeather);
			FrostXConfig.save();
		}
		if (client.player == null) {
			zoomToggled = false;
			freelookToggled = false;
		}
	}

	/** Start of every frame (render thread). */
	public static void onFrame(MinecraftClient client) {
		if (zoomKey == null) return;
		FrostXConfig cfg = FrostXConfig.get();
		boolean inGame = client.player != null && client.currentScreen == null;
		if (!cfg.zoomToggle) zoomToggled = false;
		if (!cfg.freelookToggle) freelookToggled = false;
		boolean zoom = client.player != null && (cfg.zoomToggle ? zoomToggled : inGame && zoomKey.isPressed());
		boolean look = client.player != null && (cfg.freelookToggle ? freelookToggled : inGame && freelookKey.isPressed());
		Zoom.update(zoom);
		FreeLook.update(client, look);
	}

	private static void announce(MinecraftClient client, String key, boolean on) {
		if (client.inGameHud == null) return;
		Text state = Text.translatable(on ? "options.on" : "options.off")
				.formatted(on ? Formatting.GREEN : Formatting.RED);
		client.inGameHud.setOverlayMessage(Text.translatable("frostx.toggle.message", Text.translatable(key), state), false);
	}
}
