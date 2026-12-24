package dev.nitrogenium.util.map;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import dev.nitrogenium.gui.cryo.CryoButton;
import org.lwjgl.glfw.GLFW;

/** Keys (B: waypoint here, J: list, M: full map, unbound: minimap on/off) and a "Waypoints" button in the pause menu for touch screens. */
public final class WaypointKeys {
	private static KeyMapping addKey, listKey, mapKey, fullMapKey;

	private WaypointKeys() {
	}

	public static void register(KeyMapping.Category category) {
		addKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nitrogenium.waypoint_add", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, category));
		listKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nitrogenium.waypoint_list", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, category));
		mapKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nitrogenium.minimap", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		fullMapKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.nitrogenium.full_map", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, category));
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof PauseScreen) || client.level == null) return;
			Screens.getButtons(screen).add(new CryoButton(4, 4, 90, 20, Component.translatable("nitrogenium.waypoint.title"),
					b -> client.setScreen(new WaypointScreen(screen))));
			Screens.getButtons(screen).add(new CryoButton(4, 26, 90, 20, Component.translatable("nitrogenium.map.title"),
					b -> client.setScreen(dev.nitrogenium.far.FarScreen.map(screen))));
		});
	}

	/** The key that opens the map closes it too. */
	public static boolean isMapKey(net.minecraft.client.input.KeyEvent key) {
		return fullMapKey != null && fullMapKey.matches(key);
	}

	public static void onTick(Minecraft client) {
		if (addKey == null) return;
		while (addKey.consumeClick()) {
			Waypoints.Waypoint wp = Waypoints.addHere(client, Waypoints.nextName());
			if (wp != null && client.gui != null) {
				client.gui.setOverlayMessage(Component.translatable("nitrogenium.waypoint.added", wp.name), false);
			}
		}
		while (listKey.consumeClick()) {
			if (client.screen == null) client.setScreen(new WaypointScreen(null));
		}
		while (fullMapKey.consumeClick()) {
			if (client.screen == null) client.setScreen(dev.nitrogenium.far.FarScreen.map(null));
		}
		while (mapKey.consumeClick()) {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.minimap = !cfg.minimap;
			NitrogeniumConfig.save();
		}
	}
}
