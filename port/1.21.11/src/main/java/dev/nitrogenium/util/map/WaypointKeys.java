package dev.nitrogenium.util.map;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.FarScreen;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.util.Ui;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Keys for the marks and the maps, and buttons in the pause menu for those who have no keys. */
public final class WaypointKeys {
	private static KeyMapping add, list, small, map, film;

	private WaypointKeys() {
	}

	public static void register(KeyMapping.Category category) {
		add = Ui.key("key.nitrogenium.waypoint_add", GLFW.GLFW_KEY_B, category);
		list = Ui.key("key.nitrogenium.waypoint_list", GLFW.GLFW_KEY_J, category);
		small = Ui.unboundKey("key.nitrogenium.minimap", category);
		map = Ui.key("key.nitrogenium.full_map", GLFW.GLFW_KEY_M, category);
		film = Ui.unboundKey("key.nitrogenium.film", category);
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof PauseScreen) || client.level == null) return;
			var all = Screens.getButtons(screen);
			all.add(new CryoButton(4, 4, 90, 20, Component.translatable("nitrogenium.map.title"), b -> client.setScreen(FarScreen.map(screen))));
			all.add(new CryoButton(4, 26, 90, 20, Component.translatable("nitrogenium.waypoint.title"), b -> client.setScreen(new WaypointScreen(screen))));
			all.add(new CryoButton(4, 48, 90, 20, Component.translatable("nitrogenium.film.title"), b -> client.setScreen(new dev.nitrogenium.film.FilmScreen(screen))));
		});
	}

	/** The key that opens the map closes it too. */
	public static boolean isMapKey(KeyEvent key) {
		return map != null && map.matches(key);
	}

	public static void onTick(Minecraft client) {
		if (add == null) return;
		while (add.consumeClick()) {
			Waypoints.Waypoint p = Waypoints.addHere(client, Waypoints.nextName());
			if (p != null) Ui.overlay(client, Component.translatable("nitrogenium.waypoint.added", p.name));
		}
		while (list.consumeClick()) if (Ui.noScreen(client)) client.setScreen(new WaypointScreen(null));
		while (map.consumeClick()) if (Ui.noScreen(client)) client.setScreen(FarScreen.map(null));
		while (film.consumeClick()) if (Ui.noScreen(client)) client.setScreen(new dev.nitrogenium.film.FilmScreen(null));
		while (small.consumeClick()) {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.minimap = !cfg.minimap;
			NitrogeniumConfig.save();
		}
	}
}
