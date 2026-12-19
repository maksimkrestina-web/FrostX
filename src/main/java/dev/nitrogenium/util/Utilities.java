package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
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
	private static KeyBinding lightOverlayKey;
	private static KeyBinding chunkBordersKey;
	private static boolean zoomToggled;
	private static boolean freelookToggled;

	private Utilities() {
	}

	public static void registerKeys(KeyBinding.Category category) {
		zoomKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				// Z: C is vanilla's "save hotbar activator" (creative). Players who already bound zoom keep their key.
				"key.nitrogenium.zoom", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Z, category));
		freelookKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.nitrogenium.freelook", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, category));
		fullbrightKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.nitrogenium.fullbright", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		infoHudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.nitrogenium.info_hud", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		hideWeatherKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.nitrogenium.hide_weather", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		lightOverlayKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.nitrogenium.light_overlay", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, category));
		chunkBordersKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.nitrogenium.chunk_borders", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		AutoWalk.register(category);
	}

	public static KeyBinding zoomKey() {
		return zoomKey;
	}

	public static KeyBinding freelookKey() {
		return freelookKey;
	}

	/** Client tick: toggles. */
	public static void onTick(MinecraftClient client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		while (zoomKey.wasPressed()) {
			if (cfg.zoomToggle) zoomToggled = !zoomToggled;
		}
		while (freelookKey.wasPressed()) {
			if (cfg.freelookToggle) freelookToggled = !freelookToggled;
		}
		while (fullbrightKey.wasPressed()) {
			cfg.fullbright = !cfg.fullbright;
			announce(client, "nitrogenium.option.fullbright", cfg.fullbright);
			NitrogeniumConfig.save();
		}
		while (infoHudKey.wasPressed()) {
			cfg.infoHud = !cfg.infoHud;
			NitrogeniumConfig.save();
		}
		while (lightOverlayKey.wasPressed()) {
			cfg.lightOverlay = !cfg.lightOverlay;
			announce(client, "nitrogenium.option.light_overlay", cfg.lightOverlay);
			NitrogeniumConfig.save();
		}
		while (chunkBordersKey.wasPressed()) {
			cfg.chunkBorders = !cfg.chunkBorders;
			announce(client, "nitrogenium.option.chunk_borders", cfg.chunkBorders);
			NitrogeniumConfig.save();
		}
		AutoWalk.onTick(client);
		while (hideWeatherKey.wasPressed()) {
			cfg.hideWeather = !cfg.hideWeather;
			announce(client, "nitrogenium.option.hide_weather", cfg.hideWeather);
			NitrogeniumConfig.save();
		}
		if (client.player == null) {
			zoomToggled = false;
			freelookToggled = false;
		}
	}

	/** Start of every frame (render thread). */
	public static void onFrame(MinecraftClient client) {
		if (zoomKey == null) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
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
		client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.toggle.message", Text.translatable(key), state), false);
	}
}
