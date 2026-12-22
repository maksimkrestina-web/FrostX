package dev.nitrogenium.util.chat;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Copying chat messages. Vanilla chat text cannot be selected, and on a phone there is no way to
 * get a coordinate or a link out of it. Received messages are kept (last 200) and a button in the
 * chat screen opens a list where a tap copies the message. A message repeated right after itself
 * (server spam, the same broadcast every few seconds) is kept once with a repeat count, so it
 * does not push everything else out of the 200.
 */
public final class ChatCopy {
	static final int MAX = 200;
	private static final ArrayDeque<Entry> HISTORY = new ArrayDeque<>();
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	record Entry(String time, Component text, String plain, int repeats) {
	}

	private ChatCopy() {
	}

	public static void register() {
		ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, timestamp) -> add(message));
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) add(message);
		});
		ScreenEvents.AFTER_INIT.register(ChatCopy::afterInit);
	}

	private static synchronized void add(Component message) {
		if (message == null) return;
		String plain = message.getString();
		String time = LocalTime.now().format(TIME);
		Entry last = HISTORY.peekLast();
		if (last != null && last.plain().equals(plain)) {
			HISTORY.removeLast();
			HISTORY.addLast(new Entry(time, message, plain, last.repeats() + 1));
			return;
		}
		HISTORY.addLast(new Entry(time, message, plain, 1));
		while (HISTORY.size() > MAX) HISTORY.removeFirst();
	}

	static synchronized List<Entry> snapshot() {
		return new ArrayList<>(HISTORY);
	}

	private static void insertCoordinates(Minecraft client, Screen screen) {
		if (client.player == null) return;
		for (var child : screen.children()) {
			if (!(child instanceof net.minecraft.client.gui.components.EditBox input)) continue;
			var p = client.player.blockPosition();
			String dim = dev.nitrogenium.util.map.Waypoints.dimension(client);
			String name = Component.translatableWithFallback("nitrogenium.dimension." + dim.substring(dim.indexOf(':') + 1).replace('/', '.'), dim).getString();
			String before = input.getValue();
			input.insertText((before.isEmpty() || before.endsWith(" ") ? "" : " ") + p.getX() + " " + p.getY() + " " + p.getZ() + " (" + name + ")");
			screen.setFocused(input);
			return;
		}
	}

	private static void afterInit(Minecraft client, Screen screen, int width, int height) {
		if (!(screen instanceof ChatScreen) || !NitrogeniumConfig.get().chatCopy) return;
		// your coordinates into the message being typed: long to type on a phone
		Screens.getWidgets(screen).add(new CryoButton(width - 48, 4, 20, 20, Component.literal("\u2316"), btn -> insertCoordinates(client, screen))
				.tooltip(Component.translatable("nitrogenium.chat.coordinates")));
		Screens.getWidgets(screen).add(new CryoButton(width - 24, 4, 20, 20, Component.literal("\u29c9"),
				btn -> client.gui.setScreen(new ChatCopyScreen(screen))).tooltip(Component.translatable("nitrogenium.chat.copy_open")));
	}
}
