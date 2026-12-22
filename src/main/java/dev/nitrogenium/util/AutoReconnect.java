package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import dev.nitrogenium.gui.cryo.CryoButton;

/**
 * A "Reconnect" button on the disconnect screen, with an automatic countdown. Mobile networks drop
 * often, and typing the address again on a phone is slow.
 * <ul>
 *   <li>Exponential backoff with a little random spread: about 5, 10, 20, 40, 60, 60 s
 *       ({@link Backoff#delaySeconds}); after six tries it waits for a tap. The tries reset once a
 *       connection has lasted half a minute: a server that lets the player in and throws them out
 *       at once is not hammered forever.</li>
 *   <li>The ✕ button cancels the countdown; leaving the screen cancels it as well.</li>
 *   <li>No automatic retry when the server said why it does not want the player (ban, whitelist,
 *       kicked by an operator, wrong game version, logged in elsewhere): the manual button stays.</li>
 * </ul>
 */
public final class AutoReconnect {
	static final int MAX_ATTEMPTS = 6;
	/** Disconnect reasons that a retry cannot fix. */
	private static final String[] FINAL_REASONS = {"multiplayer.disconnect.banned", "multiplayer.disconnect.banned_ip",
			"multiplayer.disconnect.not_whitelisted", "multiplayer.disconnect.kicked", "multiplayer.disconnect.outdated_client",
			"multiplayer.disconnect.incompatible", "multiplayer.disconnect.duplicate_login", "multiplayer.disconnect.unverified_username"};
	private static ServerData lastServer;
	private static int attempts;
	private static long joinedAt;
	private static final long STABLE_MS = 30_000;

	private AutoReconnect() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			ServerData info = client.getCurrentServer();
			if (info != null && !client.isLocalServer()) {
				lastServer = info;
				joinedAt = System.currentTimeMillis();
			}
		});
		ScreenEvents.AFTER_INIT.register(AutoReconnect::afterInit);
	}

	// countdown of the disconnect screen on display; survives the screen's re-init on resize
	private static Screen countdownScreen;
	private static int ticksLeft = -1;
	private static CryoButton button;

	private static void afterInit(Minecraft client, Screen screen, int width, int height) {
		if (!(screen instanceof DisconnectedScreen) || lastServer == null) return;
		ServerData server = lastServer;
		if (countdownScreen != screen) {
			countdownScreen = screen;
			if (joinedAt != 0 && System.currentTimeMillis() - joinedAt >= STABLE_MS) attempts = 0;
			joinedAt = 0;
			boolean auto = NitrogeniumConfig.get().autoReconnect && attempts < MAX_ATTEMPTS && !finalReason(screen);
			ticksLeft = auto ? Backoff.delaySeconds(attempts, Math.random()) * 20 : -1;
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
		button = new CryoButton(width / 2 - 100, height - 30, 152, 20, label(ticksLeft), b -> reconnect(client, server)).primary();
		CryoButton cancel = new CryoButton(width / 2 + 56, height - 30, 44, 20, Component.literal("\u2715"), b -> {
			ticksLeft = -1;
			button.setMessage(label(-1));
			b.active = false;
		}).danger();
		cancel.active = ticksLeft >= 0;
		Screens.getWidgets(screen).add(button);
		Screens.getWidgets(screen).add(cancel);
	}

	/** True when the server's reason says a retry will not help. */
	private static boolean finalReason(Screen screen) {
		if (!(screen instanceof dev.nitrogenium.mixin.util.DisconnectedScreenAccessor a)) return false;
		try {
			var info = a.nitrogenium$info();
			Component reason = info == null ? null : info.reason();
			return reason != null && isFinal(reason);
		} catch (Throwable t) {
			return false;
		}
	}

	private static boolean isFinal(Component reason) {
		if (reason.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t) {
			for (String k : FINAL_REASONS) if (t.getKey().startsWith(k)) return true;
		}
		for (Component sibling : reason.getSiblings()) if (isFinal(sibling)) return true;
		return false;
	}

	private static Component label(int ticks) {
		return ticks < 0 ? Component.translatable("nitrogenium.reconnect.now")
				: Component.translatable("nitrogenium.reconnect.in", (ticks + 19) / 20);
	}

	private static void reconnect(Minecraft client, ServerData server) {
		attempts++;
		ticksLeft = -1;
		countdownScreen = null;
		ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), client, ServerAddress.parseString(server.ip), server, false, null);
	}
}
