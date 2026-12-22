package dev.nitrogenium.gui.option;

import java.util.Locale;

/**
 * Matching for the options search field. Case-insensitive, "ё" equals "е", extra spaces are
 * ignored, and every word of the query has to occur somewhere in the option's name or description
 * (in any order), so "тени солн" finds "Тени от солнца" and "sun shadow" finds "Sun shadows".
 * A match in the name ranks above a match only in the description.
 */
public final class OptionSearch {
	/** No match. */
	public static final int NONE = 0;
	/** Every word found, at least one only in the description. */
	public static final int DESCRIPTION = 1;
	/** Every word found in the name. */
	public static final int NAME = 2;

	private OptionSearch() {
	}

	public static String normalize(String s) {
		if (s == null) return "";
		String n = s.toLowerCase(Locale.ROOT).replace('ё', 'е');
		StringBuilder b = new StringBuilder(n.length());
		boolean space = true;
		for (int i = 0; i < n.length(); i++) {
			char ch = n.charAt(i);
			boolean ws = Character.isWhitespace(ch) || ch == '«' || ch == '»' || ch == '"';
			if (ws) {
				if (!space) b.append(' ');
				space = true;
			} else {
				b.append(ch);
				space = false;
			}
		}
		int len = b.length();
		if (len > 0 && b.charAt(len - 1) == ' ') b.setLength(len - 1);
		return b.toString();
	}

	/** Words of an already normalized query. */
	public static String[] words(String normalizedQuery) {
		return normalizedQuery.isEmpty() ? new String[0] : normalizedQuery.split(" ");
	}

	/** {@link #NAME}, {@link #DESCRIPTION} or {@link #NONE}; name and description must be normalized. */
	public static int match(String[] words, String name, String description) {
		if (words.length == 0) return NONE;
		boolean allInName = true;
		for (String w : words) {
			boolean inName = name.contains(w);
			if (!inName && !description.contains(w)) return NONE;
			allInName &= inName;
		}
		return allInName ? NAME : DESCRIPTION;
	}
}
