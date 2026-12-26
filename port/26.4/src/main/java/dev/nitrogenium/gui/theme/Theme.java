package dev.nitrogenium.gui.theme;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.client.gui.screens.inventory.LecternScreen;

/**
 * The whole interface of the game in the style of the mod. Its pictures are painted anew from those that are loaded ({@link Paint},
 * {@link ThemeTextures}), plain rectangles and dark letters the game draws in code change their colour on the way to the screen.
 * Nothing is loaded again when it is switched, so it can be tried part by part.
 */
public final class Theme {
	/** Read for every rectangle: kept here, not in the settings. */
	private static boolean on, menus, windows, hud, hearts, chat, title, smooth;
	private static int base = 0x0b1017, accent = 0x38bdf8, bright = 0x7dd3fc;
	private static Paint.Style style = new Paint.Style(accent, bright, base, 0.1f, true);
	/** The chat is being drawn; notes in the corner are. */
	public static boolean inChat, inToasts;

	private Theme() {
	}

	/** Takes over the settings. True if pictures have to be painted again. */
	public static boolean read() {
		NitrogeniumConfig c = NitrogeniumConfig.get();
		Palette p = c.themePalette == null ? Palette.ICE : c.themePalette;
		long before = state();
		float clear = (float) c.themeClear;
		on = c.theme;
		menus = on && c.themeMenus;
		windows = on && c.themeWindows;
		hud = on && c.themeHud;
		hearts = on && c.themeHearts;
		chat = on && c.themeChat;
		title = on && c.themeTitle;
		smooth = on && c.themeSmooth;
		boolean other = p.accent != accent || p.base != base || style.clear != clear;
		accent = p.accent;
		bright = p.bright;
		base = p.base;
		style = new Paint.Style(accent, bright, base, clear, true);
		CryoTheme.colours(p);
		return state() != before || on && other;
	}

	private static long state() {
		return (menus ? 1 : 0) | (windows ? 2 : 0) | (hud ? 4 : 0) | (hearts ? 8 : 0);
	}

	private static int seen, quiet;

	/** Every tick: a change of the settings shows as soon as nobody drags a slider any more. */
	public static void onTick() {
		NitrogeniumConfig c = NitrogeniumConfig.get();
		int key = ((c.themePalette == null ? 0 : c.themePalette.ordinal()) * 101 + (int) Math.round(c.themeClear * 100)) << 8 | (c.theme ? 1 : 0) | (c.themeMenus ? 2 : 0) | (c.themeWindows ? 4 : 0)
				| (c.themeHud ? 8 : 0) | (c.themeHearts ? 16 : 0) | (c.themeChat ? 32 : 0) | (c.themeTitle ? 64 : 0) | (c.themeSmooth ? 128 : 0);
		if (key == seen) return;
		if (key >> 8 != seen >> 8 && ++quiet < 4 && last == key || last != key && key >> 8 != seen >> 8) {
			if (last != key) quiet = 0;
			last = key;
			return;
		}
		last = key;
		quiet = 0;
		seen = key;
		if (read()) ThemeTextures.refresh();
	}

	private static int last;

	public static boolean on() {
		return on;
	}

	public static boolean menus() {
		return menus;
	}

	public static boolean windows() {
		return windows;
	}

	public static boolean hud() {
		return hud;
	}

	public static boolean chat() {
		return chat;
	}

	public static boolean title() {
		return title;
	}

	/** Buttons light up slowly, the chosen slot glides, messages slide in. */
	public static boolean smooth() {
		return smooth;
	}

	public static int accent() {
		return accent;
	}

	public static int bright() {
		return bright;
	}

	public static int base() {
		return base;
	}

	// ---------------------------------------------------------------- pictures

	/**
	 * A picture in the style.
	 *
	 * @param path below {@code textures/gui/}, without {@code .png}; {@code sprites/...} for what lies in the atlas
	 * @param own  false: it belongs to another mod
	 * @return null if it stays as it is
	 */
	static int[] paint(String path, boolean own, int[] pixels, int w, int h) {
		if (!on || w < 2 || h < 2 || !part(path) || !own && !path.startsWith("container/")) return null;
		try {
			return Paint.paint(path, pixels, w, h, style);
		} catch (RuntimeException e) { // a picture of a kind nobody has thought of
			return null;
		}
	}

	private static boolean part(String p) {
		if (p.startsWith("container/") || p.equals("recipe_book") || p.startsWith("sprites/container/") || p.startsWith("sprites/recipe_book/") || p.startsWith("sprites/gamemode_switcher/")) return windows;
		if (p.startsWith("sprites/hud/heart/") || p.startsWith("sprites/hud/food") || p.startsWith("sprites/hud/armor") || p.startsWith("sprites/hud/air")) return hearts;
		if (p.startsWith("sprites/hud/") || p.startsWith("sprites/boss_bar/")) return hud;
		return menus;
	}

	// ---------------------------------------------------------------- what the game draws in code

	/** Black and grey surfaces take the dark of the style. */
	public static int surface(int c) {
		if (!on || c >>> 24 == 0) return c;
		int rgb = c & 0xffffff;
		if (inChat) return !chat ? c : rgb == 0 ? c | base : rgb == 0xd0d0d0 ? c & 0xff000000 | accent : c;
		// behind a window: the world stays visible
		if (rgb == 0x101010) return Math.round((c >>> 24) * 0.74f) << 24 | base;
		if (rgb == 0 || rgb == 0x505050) return c & 0xff000000 | base;
		// the bar of a world that is being loaded
		return c == 0xff00ff00 && menus ? 0xff000000 | accent : c;
	}

	/** Dark letters were meant for a light window. */
	public static int text(int c, boolean shadow) {
		if (shadow || !on) return c;
		int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
		if (r * 299 + g * 587 + b * 114 > 105_000) return c;
		if (!(inToasts ? menus : windows || menus) || !inToasts && paper()) return c;
		// the letters of an enchantment one cannot have
		if ((c & 0xffffff) == 0x342f25) return c & 0xff000000 | 0x64748b;
		int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
		if (max - min < 24) return c & 0xff000000 | (max < 40 ? 0xe2e8f0 : 0xc3d0e0);
		// what had a colour keeps some of it
		float k = 255f / max;
		return c & 0xff000000 | Paint.mix(Math.round(r * k) << 16 | Math.round(g * k) << 8 | Math.round(b * k), 0xf1f5f9, 0.45f) & 0xffffff;
	}

	/** Books and signs are read as they are. */
	private static boolean paper() {
		Screen s = Minecraft.getInstance().gui.screen();
		return s instanceof BookViewScreen || s instanceof BookEditScreen || s instanceof LecternScreen || s instanceof AbstractSignEditScreen || s != null && s.getClass().getSimpleName().contains("BookSign");
	}
}
