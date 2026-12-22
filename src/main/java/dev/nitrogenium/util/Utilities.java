package dev.nitrogenium.util;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Key bindings and per-frame state of the quality-of-life utilities. */
public final class Utilities {
	private static KeyMapping zoomKey;
	private static KeyMapping freelookKey;
	private static KeyMapping fullbrightKey;
	private static KeyMapping infoHudKey;
	private static KeyMapping hideWeatherKey;
	private static KeyMapping lightOverlayKey;
	private static KeyMapping chunkBordersKey;
	private static KeyMapping compassKey, autoToolKey;
	private static boolean zoomToggled;
	private static boolean freelookToggled;

	private Utilities() {
	}

	public static void registerKeys(KeyMapping.Category category) {
		zoomKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				// Z: C is vanilla's "save hotbar activator" (creative). Players who already bound zoom keep their key.
				"key.nitrogenium.zoom", InputConstants.Type.KEYBOARD, InputConstants.KEY_Z, category));
		freelookKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nitrogenium.freelook", InputConstants.Type.KEYBOARD, InputConstants.KEY_LALT, category));
		fullbrightKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nitrogenium.fullbright", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
		infoHudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nitrogenium.info_hud", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
		hideWeatherKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nitrogenium.hide_weather", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
		lightOverlayKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nitrogenium.light_overlay", InputConstants.Type.KEYBOARD, InputConstants.KEY_F7, category));
		chunkBordersKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.nitrogenium.chunk_borders", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
		compassKey = Ui.unboundKey("key.nitrogenium.compass", category);
		autoToolKey = Ui.unboundKey("key.nitrogenium.auto_tool", category);
		AutoWalk.register(category);
	}

	public static KeyMapping zoomKey() {
		return zoomKey;
	}

	public static KeyMapping freelookKey() {
		return freelookKey;
	}

	/** Client tick: toggles. */
	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		while (zoomKey.consumeClick()) {
			if (cfg.zoomToggle) zoomToggled = !zoomToggled;
		}
		while (freelookKey.consumeClick()) {
			if (cfg.freelookToggle) freelookToggled = !freelookToggled;
		}
		while (fullbrightKey.consumeClick()) {
			cfg.fullbright = !cfg.fullbright;
			announce(client, "nitrogenium.option.fullbright", cfg.fullbright);
			NitrogeniumConfig.save();
		}
		while (infoHudKey.consumeClick()) {
			cfg.infoHud = !cfg.infoHud;
			NitrogeniumConfig.save();
		}
		while (lightOverlayKey.consumeClick()) {
			cfg.lightOverlay = !cfg.lightOverlay;
			announce(client, "nitrogenium.option.light_overlay", cfg.lightOverlay);
			NitrogeniumConfig.save();
		}
		while (chunkBordersKey.consumeClick()) {
			cfg.chunkBorders = !cfg.chunkBorders;
			announce(client, "nitrogenium.option.chunk_borders", cfg.chunkBorders);
			NitrogeniumConfig.save();
		}
		while (compassKey.consumeClick()) {
			cfg.compassBar = !cfg.compassBar;
			NitrogeniumConfig.save();
		}
		while (autoToolKey.consumeClick()) {
			cfg.autoTool = !cfg.autoTool;
			announce(client, "nitrogenium.option.auto_tool", cfg.autoTool);
			NitrogeniumConfig.save();
		}
		AutoWalk.onTick(client);
		while (hideWeatherKey.consumeClick()) {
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
	public static void onFrame(Minecraft client) {
		if (zoomKey == null) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean inGame = client.player != null && client.gui.screen() == null;
		if (!cfg.zoomToggle) zoomToggled = false;
		if (!cfg.freelookToggle) freelookToggled = false;
		boolean zoom = client.player != null && (cfg.zoomToggle ? zoomToggled : inGame && zoomKey.isDown());
		boolean look = client.player != null && (cfg.freelookToggle ? freelookToggled : inGame && freelookKey.isDown());
		Zoom.update(zoom);
		FreeLook.update(client, look);
	}

	private static void announce(Minecraft client, String key, boolean on) {
		if (client.gui == null) return;
		Component state = Component.translatable(on ? "options.on" : "options.off")
				.withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED);
		client.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.toggle.message", Component.translatable(key), state), false);
	}
}
