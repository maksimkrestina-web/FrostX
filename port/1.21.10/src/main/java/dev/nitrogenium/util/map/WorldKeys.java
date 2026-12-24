package dev.nitrogenium.util.map;

import java.util.Locale;

/** File names of per-world data (waypoints): pure string rules, testable without the game. */
final class WorldKeys {
	private WorldKeys() {
	}

	/** "Play.Example.org:25565" and "play.example.org." are the same server. */
	static String serverKey(String address) {
		String a = address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
		if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
		if (a.endsWith(".")) a = a.substring(0, a.length() - 1);
		return a;
	}

	/** Safe file name: letters (Latin, Cyrillic), digits, dot, dash, underscore; at most 120 characters. */
	static String sanitize(String k) {
		String s = k.replaceAll("[^A-Za-z0-9._\\-\\u0400-\\u04FF]", "_");
		return s.length() > 120 ? s.substring(0, 120) : s;
	}
}
