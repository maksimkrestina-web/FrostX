package dev.nitrogenium.util.chat;

import net.minecraft.network.chat.Component;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** The last 300 lines of the chat, each with what can be done with it. The same line again and again is one with a number. */
public final class ChatHistory {
	static final int MOST = 300;
	static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

	/** @param place x, y, z or null; {@code link} a web address or null; {@code to} speaks to the player */
	record Entry(String time, Component text, String plain, int times, boolean to, int[] place, String link) {
	}

	private static final ArrayDeque<Entry> LINES = new ArrayDeque<>();

	private ChatHistory() {
	}

	/** Another line; how many times in a row it has come now. */
	static synchronized int add(Component text, String plain, boolean to) {
		Entry last = LINES.peekLast();
		int times = last != null && last.plain.equals(plain) ? last.times + 1 : 1;
		if (times > 1) LINES.removeLast();
		LINES.addLast(new Entry(LocalTime.now().format(TIME), text, plain, times, to, ChatText.place(plain), ChatText.link(plain)));
		while (LINES.size() > MOST) LINES.removeFirst();
		return times;
	}

	static synchronized List<Entry> lines() {
		return new ArrayList<>(LINES);
	}
}
