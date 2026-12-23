package dev.nitrogenium.util.map;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import dev.nitrogenium.gui.cryo.CryoButton;

/** Keys (B: waypoint here, J: list, M: full map, unbound: minimap on/off) and a "Waypoints" button in the pause menu for touch screens. */
public final class WaypointKeys {
	private static KeyMapping addKey, listKey, mapKey, fullMapKey;

	private WaypointKeys() {
	}

	public static void register(KeyMapping.Category category) {
		addKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nitrogenium.waypoint_add", InputConstants.Type.KEYBOARD, InputConstants.KEY_B, category));
		listKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nitrogenium.waypoint_list", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, category));
		mapKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nitrogenium.minimap", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
		fullMapKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nitrogenium.full_map", InputConstants.Type.KEYBOARD, InputConstants.KEY_M, category));
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof PauseScreen) || client.level == null) return;
			Screens.getWidgets(screen).add(new CryoButton(4, 4, 90, 20, Component.translatable("nitrogenium.waypoint.title"),
					b -> client.gui.setScreen(new WaypointScreen(screen))));
			Screens.getWidgets(screen).add(new CryoButton(4, 26, 90, 20, Component.translatable("nitrogenium.map.title"),
					b -> client.gui.setScreen(new FullMapScreen(screen))));
		});
	}

	public static void onTick(Minecraft client) {
		if (addKey == null) return;
		while (addKey.consumeClick()) {
			Waypoints.Waypoint wp = Waypoints.addHere(client, Waypoints.nextName());
			if (wp != null && client.gui != null) {
				client.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.waypoint.added", wp.name), false);
			}
		}
		while (listKey.consumeClick()) {
			if (client.gui.screen() == null) client.gui.setScreen(new WaypointScreen(null));
		}
		while (fullMapKey.consumeClick()) {
			if (client.gui.screen() == null) client.gui.setScreen(new FullMapScreen(null));
		}
		while (mapKey.consumeClick()) {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.minimap = !cfg.minimap;
			NitrogeniumConfig.save();
		}
	}
}
