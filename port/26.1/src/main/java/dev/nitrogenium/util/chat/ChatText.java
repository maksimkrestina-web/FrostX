package dev.nitrogenium.util.chat;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a line of the chat says: who wrote it, whether it speaks to somebody, places and links in it. Text only, nothing of the game. */
public final class ChatText {
	private static final Pattern PLACE = Pattern.compile("(?<![\\w.:/-])(-?\\d{1,8})[ ,;/]{1,3}(-?\\d{1,3})[ ,;/]{1,3}(-?\\d{1,8})(?![\\w:/]|\\.\\d)");
	private static final Pattern LABELLED = Pattern.compile("(?i)x\\s*[:=]?\\s*(-?\\d{1,8})[\\s,;]+y\\s*[:=]?\\s*(-?\\d{1,3})[\\s,;]+z\\s*[:=]?\\s*(-?\\d{1,8})");
	private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\"]+");

	private ChatText() {
	}

	private static boolean word(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}

	/** What may stand between the name of who speaks and the words. */
	private static boolean divides(char c) {
		return c == ':' || c == '>' || c == '\u00bb' || c == '\u203a' || c == '\u2192';
	}

	/** Where a name stands in a line as a whole word, from there on; -1 if it does not. */
	private static int find(String line, String name, int from) {
		for (int i = line.indexOf(name, from); i >= 0; i = line.indexOf(name, i + 1)) {
			int end = i + name.length();
			if ((i == 0 || !word(line.charAt(i - 1))) && (end == line.length() || !word(line.charAt(end)))) return i;
		}
		return -1;
	}

	/** Whether that name, at that place, is where the one who speaks is named: nobody has spoken before it and something divides it from what follows. */
	private static boolean speaks(String line, int start, int end) {
		for (int i = 0; i < start; i++) {
			char c = line.charAt(i);
			if (!divides(c)) continue;
			// the colon of a clock divides nothing
			if (c == ':' && i > 0 && i + 1 < line.length() && Character.isDigit(line.charAt(i - 1)) && Character.isDigit(line.charAt(i + 1))) continue;
			return false;
		}
		for (int i = end; i < line.length() && i < end + 4; i++) {
			char c = line.charAt(i);
			if (divides(c)) return true;
			if (c != ' ' && c != ']' && c != ')') return false;
		}
		return false;
	}

	/** Speaks to that player: "Alexander" is not Alex, and "[VIP] Alex: hi" was written by Alex. */
	public static boolean mentions(String line, String name) {
		if (line == null || name == null || name.length() < 3) return false;
		String l = line.toLowerCase(Locale.ROOT), n = name.toLowerCase(Locale.ROOT);
		int i = find(l, n, 0);
		return i >= 0 && !speaks(l, i, i + n.length());
	}

	/** Which of these players wrote the line; null if none did. */
	public static String sender(String line, Collection<String> names) {
		String best = null;
		int at = Integer.MAX_VALUE;
		for (String n : names) {
			int i = n.isEmpty() ? -1 : find(line, n, 0);
			if (i < 0 || i >= at || i > 48 || !speaks(line, i, i + n.length())) continue;
			best = n;
			at = i;
		}
		return best;
	}

	/** x, y and z somebody has written down; null if there are none. */
	public static int[] place(String line) {
		Matcher m = LABELLED.matcher(line);
		if (!m.find()) {
			m = PLACE.matcher(line);
			if (!m.find()) return null;
		}
		try {
			int x = Integer.parseInt(m.group(1)), y = Integer.parseInt(m.group(2)), z = Integer.parseInt(m.group(3));
			return Math.abs((long) x) > 30_000_000 || Math.abs((long) z) > 30_000_000 || y < -128 || y > 640 ? null : new int[]{x, y, z};
		} catch (NumberFormatException e) {
			return null;
		}
	}

	public static String link(String line) {
		Matcher m = LINK.matcher(line);
		return m.find() ? m.group() : null;
	}
}
