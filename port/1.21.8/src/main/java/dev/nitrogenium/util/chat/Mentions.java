package dev.nitrogenium.util.chat;

import java.util.Locale;

/** Whether a chat line addresses the player by name. Text only, no game classes. */
public final class Mentions {
	private Mentions() {
	}

	/**
	 * True when {@code name} stands in the line as a whole word and the line is not the player's own
	 * message. "Alexander" does not mention Alex, and "[VIP] Alex: hi" was written by Alex.
	 */
	public static boolean mentioned(String line, String name) {
		if (line == null || name == null || name.length() < 3) return false;
		String s = line.toLowerCase(Locale.ROOT), n = name.toLowerCase(Locale.ROOT);
		for (int i = s.indexOf(n); i >= 0; i = s.indexOf(n, i + 1)) {
			int end = i + n.length();
			if (i > 0 && word(s.charAt(i - 1)) || end < s.length() && word(s.charAt(end))) continue;
			return !sender(s, i, end);
		}
		return false;
	}

	/** The name is where the sender's name goes: nobody spoke before it, and a separator follows. */
	private static boolean sender(String s, int start, int end) {
		for (int i = 0; i < start; i++) {
			char c = s.charAt(i);
			if (c == '>' || c == '\u00bb' || c == '\u203a') return false;
			// a colon in a clock (12:30) is not a separator
			if (c == ':' && !(i > 0 && i + 1 < s.length() && Character.isDigit(s.charAt(i - 1)) && Character.isDigit(s.charAt(i + 1)))) return false;
		}
		for (int i = end; i < s.length() && i < end + 4; i++) {
			char c = s.charAt(i);
			if (c == ':' || c == '>' || c == '\u00bb' || c == '\u203a') return true;
			if (c != ' ' && c != ']' && c != ')') return false;
		}
		return false;
	}

	private static boolean word(char c) {
		return Character.isLetterOrDigit(c) || c == '_';
	}
}
