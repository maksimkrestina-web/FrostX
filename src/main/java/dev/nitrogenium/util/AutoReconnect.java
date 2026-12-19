package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.Text;

/**
 * A "Reconnect" button on the disconnect screen, with an automatic countdown (5, 10, 20, 30, 30 s;
 * five tries, then it waits for a tap). The tries reset once a connection succeeds. Mobile
 * networks drop often, and typing the address again on a phone is slow.
 */
public final class AutoReconnect {
	private static final int[] DELAYS = {5, 10, 20, 30, 30};
	private static ServerInfo lastServer;
	private static int attempts;

	private AutoReconnect() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			ServerInfo info = client.getCurrentServerEntry();
			if (info != null && !client.isInSingleplayer()) {
				lastServer = info;
				attempts = 0;
			}
		});
		ScreenEvents.AFTER_INIT.register(AutoReconnect::afterInit);
	}

	// countdown of the disconnect screen on display; survives the screen's re-init on resize
	private static Screen countdownScreen;
	private static int ticksLeft = -1;
	private static ButtonWidget button;

	private static void afterInit(MinecraftClient client, Screen screen, int width, int height) {
		if (!(screen instanceof DisconnectedScreen) || lastServer == null) return;
		ServerInfo server = lastServer;
		if (countdownScreen != screen) {
			countdownScreen = screen;
			boolean auto = NitrogeniumConfig.get().autoReconnect && attempts < DELAYS.length;
			ticksLeft = auto ? DELAYS[attempts] * 20 : -1;
			ScreenEvents.afterTick(screen).register(s -> {
				if (countdownScreen != s || ticksLeft < 0) return;
				ticksLeft--;
				if (ticksLeft % 20 == 0 && button != null) button.setMessage(label(ticksLeft));
				if (ticksLeft == 0) {
					ticksLeft = -1;
					reconnect(client, server);
				}
			});
		}
		button = ButtonWidget.builder(label(ticksLeft), b -> reconnect(client, server))
				.dimensions(width / 2 - 100, height - 30, 152, 20).build();
		ButtonWidget cancel = ButtonWidget.builder(Text.literal("\u2715"), b -> {
			ticksLeft = -1;
			button.setMessage(label(-1));
			b.active = false;
		}).dimensions(width / 2 + 56, height - 30, 44, 20).build();
		cancel.active = ticksLeft >= 0;
		Screens.getButtons(screen).add(button);
		Screens.getButtons(screen).add(cancel);
	}

	private static Text label(int ticks) {
		return ticks < 0 ? Text.translatable("nitrogenium.reconnect.now")
				: Text.translatable("nitrogenium.reconnect.in", (ticks + 19) / 20);
	}

	private static void reconnect(MinecraftClient client, ServerInfo server) {
		attempts++;
		ticksLeft = -1;
		countdownScreen = null;
		ConnectScreen.connect(new MultiplayerScreen(new TitleScreen()), client, ServerAddress.parse(server.address), server, false, null);
	}
}
