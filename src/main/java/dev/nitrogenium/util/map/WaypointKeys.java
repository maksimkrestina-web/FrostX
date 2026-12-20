package dev.nitrogenium.util.map;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import dev.nitrogenium.gui.cryo.CryoButton;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Keys (B: waypoint here, J: list, M: full map, unbound: minimap on/off) and a "Waypoints" button in the pause menu for touch screens. */
public final class WaypointKeys {
	private static KeyBinding addKey, listKey, mapKey, fullMapKey;

	private WaypointKeys() {
	}

	public static void register(KeyBinding.Category category) {
		addKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nitrogenium.waypoint_add", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, category));
		listKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nitrogenium.waypoint_list", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_J, category));
		mapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nitrogenium.minimap", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
		fullMapKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nitrogenium.full_map", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_M, category));
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof GameMenuScreen) || client.world == null) return;
			Screens.getButtons(screen).add(new CryoButton(4, 4, 90, 20, Text.translatable("nitrogenium.waypoint.title"),
					b -> client.setScreen(new WaypointScreen(screen))));
			Screens.getButtons(screen).add(new CryoButton(4, 26, 90, 20, Text.translatable("nitrogenium.map.title"),
					b -> client.setScreen(new FullMapScreen(screen))));
		});
	}

	public static void onTick(MinecraftClient client) {
		if (addKey == null) return;
		while (addKey.wasPressed()) {
			Waypoints.Waypoint wp = Waypoints.addHere(client, Waypoints.nextName());
			if (wp != null && client.inGameHud != null) {
				client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.waypoint.added", wp.name), false);
			}
		}
		while (listKey.wasPressed()) {
			if (client.currentScreen == null) client.setScreen(new WaypointScreen(null));
		}
		while (fullMapKey.wasPressed()) {
			if (client.currentScreen == null) client.setScreen(new FullMapScreen(null));
		}
		while (mapKey.wasPressed()) {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.minimap = !cfg.minimap;
			NitrogeniumConfig.save();
		}
	}
}
