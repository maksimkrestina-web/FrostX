package dev.nitrogenium.core.detect;

import java.util.Locale;

/**
 * Known Android Java launchers. Zalith, Amethyst and MojoLauncher are PojavLauncher forks and
 * still carry Pojav environment variables, so they are matched first by their own package names.
 */
public enum Launcher {
	ZALITH("Zalith Launcher", new String[]{"com.movtery.zalithlauncher", "zalithlauncher", "zalith"}),
	AMETHYST("Amethyst Launcher", new String[]{"org.angelauncher", "angelaura"}),
	MOJO("MojoLauncher", new String[]{"git.artdeell.mojo", "mojolauncher"}),
	FCL("Fold Craft Launcher", new String[]{"com.tungsten.fcl", "fcl_nativedir", "foldcraftlauncher"}),
	POJAV("PojavLauncher", new String[]{"net.kdt.pojavlaunch", "pojav"}),
	ANDROID_OTHER("Android launcher", new String[0]),
	DESKTOP("Desktop", new String[0]);

	private final String displayName;
	private final String[] markers;

	Launcher(String displayName, String[] markers) {
		this.displayName = displayName;
		this.markers = markers;
	}

	public String displayName() {
		return displayName;
	}

	public boolean isMobile() {
		return this != DESKTOP;
	}

	/** @param haystack lower-cased concatenation of environment variables and JVM properties */
	static Launcher match(String haystack, boolean android) {
		String h = haystack.toLowerCase(Locale.ROOT);
		for (Launcher launcher : values()) {
			for (String marker : launcher.markers) {
				if (h.contains(marker)) {
					return launcher;
				}
			}
		}
		return android ? ANDROID_OTHER : DESKTOP;
	}
}
