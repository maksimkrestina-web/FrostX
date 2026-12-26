package dev.nitrogenium.util.view;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;

/** Zoom and free look: held, or pressed once if the player likes it better. */
public final class ViewKeys {
	private static KeyMapping zoom, look;
	private static boolean zoomOn, lookOn;

	private ViewKeys() {
	}

	public static void register(KeyMapping.Category category) {
		// not C: that belongs to the saved hotbars of creative mode
		zoom = Ui.key("key.nitrogenium.zoom", InputConstants.KEY_Z, category);
		look = Ui.key("key.nitrogenium.freelook", InputConstants.KEY_LALT, category);
	}

	public static KeyMapping zoomKey() {
		return zoom;
	}

	public static KeyMapping freelookKey() {
		return look;
	}

	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		while (zoom.consumeClick()) zoomOn = cfg.zoomToggle && !zoomOn;
		while (look.consumeClick()) lookOn = cfg.freelookToggle && !lookOn;
		if (client.player == null || !cfg.zoomToggle) zoomOn = false;
		if (client.player == null || !cfg.freelookToggle) lookOn = false;
	}

	public static void onFrame(Minecraft client) {
		if (zoom == null) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean free = client.player != null && Ui.noScreen(client);
		Zoom.update(client, client.player != null && (cfg.zoomToggle ? zoomOn : free && zoom.isDown()));
		FreeLook.update(client, client.player != null && (cfg.freelookToggle ? lookOn : free && look.isDown()));
	}
}
