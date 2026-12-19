package dev.nitrogenium.util.chat;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Copying chat messages. Vanilla chat text cannot be selected, and on a phone there is no way to
 * get a coordinate or a link out of it. Received messages are kept (last 200) and a button in the
 * chat screen opens a list where a tap copies the message.
 */
public final class ChatCopy {
	static final int MAX = 200;
	private static final ArrayDeque<Entry> HISTORY = new ArrayDeque<>();
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	record Entry(String time, Text text, String plain) {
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

	private static synchronized void add(Text message) {
		if (message == null) return;
		HISTORY.addLast(new Entry(LocalTime.now().format(TIME), message, message.getString()));
		while (HISTORY.size() > MAX) HISTORY.removeFirst();
	}

	static synchronized List<Entry> snapshot() {
		return new ArrayList<>(HISTORY);
	}

	private static void afterInit(MinecraftClient client, Screen screen, int width, int height) {
		if (!(screen instanceof ChatScreen) || !NitrogeniumConfig.get().chatCopy) return;
		ButtonWidget b = ButtonWidget.builder(Text.literal("\u29c9"), btn -> client.setScreen(new ChatCopyScreen(screen)))
				.dimensions(width - 24, 4, 20, 20)
				.tooltip(Tooltip.of(Text.translatable("nitrogenium.chat.copy_open")))
				.build();
		Screens.getButtons(screen).add(b);
	}
}
