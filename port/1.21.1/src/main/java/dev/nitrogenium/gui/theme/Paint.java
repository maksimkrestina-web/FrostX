package dev.nitrogenium.gui.theme;

import java.util.Arrays;

/**
 * Turns pictures of the game's interface into the style of the mod: from the picture that is loaded (the game's own or that of a
 * resource pack) comes the shape, from here the surface. Buttons, fields, bars and the like are drawn anew, windows with their
 * slots are taken apart by their bevels, everything else keeps its form and gets other colours. Works on numbers only (0xAARRGGBB,
 * row by row), at any size of a picture.
 */
public final class Paint {
	/** Surfaces, lines and light of a style; all others are mixed from these. */
	public static final class Style {
		public final int accent, bright, base;
		/** How much of the world shines through windows, 0 to 1. */
		public final float clear;
		public final boolean hearts;
		final int panel, raised, field, line, soft, slot, slotLine, dim, deep;

		public Style(int accent, int bright, int base, float clear, boolean hearts) {
			this.accent = accent & 0xffffff;
			this.bright = bright & 0xffffff;
			this.base = base & 0xffffff;
			this.clear = clear;
			this.hearts = hearts;
			int solid = Math.round(255 * (1f - clear));
			panel = alpha(mix(this.base, 0x2a3a52, 0.18f), solid);
			raised = alpha(mix(this.base, 0x3a5070, 0.30f), Math.min(255, solid + 12));
			field = alpha(mix(this.base, 0x000000, 0.25f), Math.min(255, solid + 4));
			line = alpha(this.accent, 0x99);
			soft = alpha(mix(this.accent, 0x64748b, 0.45f), 0x66);
			slot = alpha(mix(this.base, 0x000000, 0.35f), Math.min(255, Math.round(solid * 0.95f)));
			slotLine = alpha(mix(this.accent, 0x334155, 0.55f), 0x88);
			dim = 0x94a3b8;
			deep = mix(this.accent, this.base, 0.42f);
		}
	}

	private final Style s;
	private int[] in, out;
	private int w, h;
	/** Points of the picture for one of the game's. */
	private int k;

	private Paint(Style s) {
		this.s = s;
	}

	/**
	 * @param name path below {@code textures/gui/}, without {@code .png}
	 * @return the new picture, or null if it stays as it is
	 */
	public static int[] paint(String name, int[] pixels, int width, int height, Style style) {
		Paint p = new Paint(style);
		p.in = pixels;
		p.w = width;
		p.h = height;
		p.k = 1;
		p.out = new int[pixels.length];
		return p.any(name) ? p.out : null;
	}

	// ---------------------------------------------------------------- what is drawn how

	private boolean any(String n) {
		if (n.startsWith("sprites/")) return sprite(n.substring(8));
		if (n.startsWith("container/")) return n.contains("gamemode_switcher") ? recolour() : window();
		if (n.startsWith("advancements/") && n.endsWith("/window") || n.equals("advancements/window") || n.equals("recipe_book")) return window();
		return switch (n) {
			case "menu_background" -> plain(alpha(s.base, 0xd0), -1);
			case "inworld_menu_background" -> plain(alpha(s.base, 0x90), -1);
			case "menu_list_background" -> plain(alpha(mix(s.base, 0, 0.4f), 0x70), -1);
			case "inworld_menu_list_background" -> plain(alpha(mix(s.base, 0, 0.4f), 0x60), -1);
			case "tab_header_background" -> plain(alpha(mix(s.base, 0x2a3a52, 0.2f), 0xe6), -1);
			case "header_separator", "inworld_header_separator" -> plain(0, h - unit(2));
			case "footer_separator", "inworld_footer_separator" -> plain(0, 0);
			default -> false;
		};
	}

	private boolean sprite(String n) {
		int slash = n.lastIndexOf('/');
		String group = slash < 0 ? "" : n.substring(0, slash), name = n.substring(slash + 1);
		boolean lit = name.endsWith("_highlighted") || name.endsWith("_hovered"), off = name.endsWith("_disabled");
		String plain = lit ? name.substring(0, name.lastIndexOf('_')) : off ? name.substring(0, name.length() - 9) : name;
		switch (group) {
			case "widget":
				switch (plain) {
					case "button":
						scale(20, h);
						return button(lit, off, false);
					case "slider":
						scale(20, h);
						return field(lit);
					case "slider_handle":
						scale(20, h);
						return handle(lit);
					case "text_field":
						scale(20, h);
						return field(lit);
					case "checkbox":
						return check(false, lit);
					case "checkbox_selected":
						return check(true, lit);
					case "tab":
						return tab(false, lit);
					case "tab_selected":
						return tab(true, lit);
					case "scroller":
						scale(6, w);
						return bar(alpha(s.bright, 0xb0), alpha(s.accent, 0xb0));
					case "scroller_background":
						return plain(alpha(mix(s.base, 0, 0.4f), 0x80), -1);
					case "slot_frame":
						return recolour();
					case "cross_button":
						return cross(lit);
					case "locked_button", "unlocked_button":
						scale(20, w);
						return iconButton(lit, off, false);
					default:
						return false;
				}
			case "dialog":
				return iconButton(lit, off, false);
			case "social_interactions":
				return plain.endsWith("button") ? iconButton(lit, off, false) : plain.equals("background") && window();
			case "popup":
				return panel(s.panel, s.line);
			case "tooltip":
				return name.endsWith("frame") ? frame() : shape(alpha(mix(s.base, 0, 0.2f), 0xf2));
			case "toast":
				return switch (name) {
					case "advancement", "now_playing", "recipe", "tutorial", "system" -> toast(name.equals("system"));
					default -> false;
				};
			case "hud":
				return hud(name);
			case "hud/heart":
				return s.hearts && flat(name.startsWith("poisoned") ? 0x84cc16 : 0);
			case "boss_bar":
				return boss(name);
			case "recipe_book":
				if (plain.startsWith("filter") || plain.startsWith("furnace_filter") || plain.equals("button")) return iconButton(lit, false, name.contains("enabled"));
				if (plain.startsWith("crafting_overlay") || plain.startsWith("furnace_overlay")) return overlay(lit, name.contains("disabled"));
				if (plain.startsWith("slot")) return slot(name.contains("uncraftable") ? 0xf43f5e : -1);
				if (plain.startsWith("page")) return arrow(lit);
				return window(!plain.startsWith("tab"));
			case "advancements":
				if (name.startsWith("box_") || name.startsWith("title_box")) return panel(name.equals("box_obtained") ? alpha(mix(s.base, 0xf59e0b, 0.42f), 0xf4) : name.equals("title_box") ? s.panel : alpha(mix(s.base, s.accent, 0.40f), 0xf4),
						name.equals("box_obtained") ? 0xfffbbf24 : alpha(s.bright, 0xd0));
				if (name.contains("_frame_")) return badge(name.endsWith("_obtained"));
				return window(false);
			case "container":
				return switch (name) {
					case "slot" -> slot(-1);
					case "slot_highlight_back" -> glow(0.30f, true);
					case "slot_highlight_front" -> glow(0.06f, false);
					default -> false;
				};
			case "container/slot":
				return ghost();
			case "container/horse":
				return window();
			case "container/bundle":
				return switch (name) {
					case "slot_background" -> panel(s.slot, s.slotLine);
					case "slot_highlight_back" -> glow(0.30f, true);
					case "slot_highlight_front" -> glow(0.06f, false);
					case "bundle_progressbar_border" -> recolour();
					case "bundle_progressbar_fill" -> plain(alpha(s.accent, 255), -1);
					case "bundle_progressbar_full" -> plain(0xfff43f5e, -1);
					default -> false;
				};
			case "container/inventory":
				return panel(alpha(mix(s.base, 0x2a3a52, 0.2f), 0xdc), name.contains("ambient") ? alpha(s.bright, 0xff) : s.line);
			case "container/creative_inventory":
				return name.startsWith("scroller") ? grip(name.endsWith("_disabled")) : window(false);
			case "container/loom", "container/stonecutter":
				if (name.startsWith("scroller")) return grip(name.endsWith("_disabled"));
				if (name.startsWith("recipe") || name.startsWith("pattern")) return button(lit, false, name.endsWith("_selected"));
				return progress();
			case "container/villager":
				if (name.startsWith("scroller")) return grip(name.endsWith("_disabled"));
				if (name.startsWith("experience_bar")) return name.endsWith("background") ? track() : name.endsWith("current") ? bar(alpha(s.bright, 255), alpha(s.accent, 255)) : bar(0xffe2f5ff, 0xffb6e3ff);
				if (name.equals("trade_arrow")) return arrow(false);
				return progress();
			case "container/beacon":
				if (name.startsWith("button")) return button(lit, off, name.endsWith("_selected"));
				return false;
			case "container/anvil":
				if (name.startsWith("text_field")) return field(!off);
				return progress();
			case "container/enchanting_table":
				if (name.startsWith("enchantment_slot")) return button(lit, off, false);
				return false;
			case "container/crafter":
				return name.equals("disabled_slot") && button(false, true, false);
			case "container/furnace", "container/blast_furnace", "container/smoker", "container/brewing_stand", "container/smithing", "container/grindstone", "container/cartography_table":
				return !name.contains("map") && !name.equals("locked") && progress();
			case "server_list", "world_list", "transferable_list":
				if (plain.contains("join") || plain.startsWith("move") || plain.contains("select")) return arrow(lit);
				return false;
			case "spectator":
				return plain.startsWith("scroll") && arrow(false);
			case "statistics":
				return plain.startsWith("sort") ? arrow(true) : plain.equals("header") && slot(-1);
			case "gamemode_switcher":
				return name.equals("slot") ? panel(s.panel, s.slotLine) : hollow(alpha(s.bright, 255));
			default:
				return false;
		}
	}

	private boolean hud(String n) {
		switch (n) {
			case "hotbar":
				scale(22, h);
				return hotbar();
			case "hotbar_selection":
				scale(23, h);
				return hollow(alpha(s.bright, 255));
			case "hotbar_offhand_left", "hotbar_offhand_right":
				return panel(alpha(s.base, Math.round(255 * (1f - s.clear) * 0.8f)), s.line);
			case "effect_background":
				return panel(s.panel, s.line);
			case "effect_background_ambient":
				return panel(s.panel, alpha(s.bright, 255));
			case "experience_bar_background", "jump_bar_background", "locator_bar_background":
				return track();
			case "experience_bar_progress":
				return bar(alpha(s.bright, 255), alpha(s.accent, 255));
			case "jump_bar_progress":
				return bar(0xffc4b5fd, 0xff8b5cf6);
			case "jump_bar_cooldown":
				return bar(0xfffda4af, 0xfff43f5e);
			case "hotbar_attack_indicator_background", "hotbar_attack_indicator_progress":
				return false;
			default:
				if (n.startsWith("food") || n.startsWith("armor") || n.startsWith("air")) return s.hearts && flat(0);
				return false;
		}
	}

	// ---------------------------------------------------------------- colours

	static int alpha(int rgb, int a) {
		return Math.max(0, Math.min(255, a)) << 24 | rgb & 0xffffff;
	}

	static int mix(int a, int b, float t) {
		int o = 0;
		for (int i = 0; i < 32; i += 8) o |= Math.round((a >>> i & 255) + ((b >>> i & 255) - (a >>> i & 255)) * t) << i;
		return o;
	}

	/** Colour {@code b} over {@code a}. */
	static int over(int a, int b) {
		int ba = b >>> 24;
		if (ba == 255 || a >>> 24 == 0) return b;
		if (ba == 0) return a;
		int aa = a >>> 24, oa = ba + aa * (255 - ba) / 255, o = oa << 24;
		for (int i = 0; i < 24; i += 8) o |= ((b >> i & 255) * ba + (a >> i & 255) * aa * (255 - ba) / 255) / oa << i;
		return o;
	}

	private static float light(int c) {
		return ((c >> 16 & 255) * 0.299f + (c >> 8 & 255) * 0.587f + (c & 255) * 0.114f) / 255f;
	}

	private static int spread(int c) {
		int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
		return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
	}

	private static int apart(int a, int b) {
		return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255));
	}

	// ---------------------------------------------------------------- shapes

	private void scale(int usual, int is) {
		k = Math.max(1, is / usual);
	}

	private int unit(int n) {
		return Math.max(1, n * k);
	}

	private void put(int x, int y, int c) {
		if (x >= 0 && y >= 0 && x < w && y < h) out[y * w + x] = over(out[y * w + x], c);
	}

	private void fill(int x, int y, int ww, int hh, int c) {
		for (int j = Math.max(0, y); j < Math.min(h, y + hh); j++) for (int i = Math.max(0, x); i < Math.min(w, x + ww); i++) out[j * w + i] = over(out[j * w + i], c);
	}

	/** A surface with clipped corners, darker or lighter towards its lower end, with a line around it. */
	private void box(int x, int y, int ww, int hh, int top, int bottom, int line) {
		int e = unit(1);
		for (int j = 0; j < hh; j++) {
			int c = mix(top, bottom, hh < 2 ? 0f : j / (float) (hh - 1));
			for (int i = 0; i < ww; i++) {
				boolean cx = i < e || i >= ww - e, cy = j < e || j >= hh - e;
				if (cx && cy) continue;
				put(x + i, y + j, cx || cy ? over(c, line) : c);
			}
		}
	}

	private boolean plain(int c, int line) {
		Arrays.fill(out, c);
		if (line >= 0) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y * w + x] = y / unit(1) == (line == 0 ? 0 : h / unit(1) - 1) ? s.line : alpha(s.base, 0x60);
		return true;
	}

	/** Where the picture is not empty: x, y, width, height. */
	private int[] bounds(int least) {
		int x0 = w, y0 = h, x1 = -1, y1 = -1;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (in[y * w + x] >>> 24 < least) continue;
				x0 = Math.min(x0, x);
				y0 = Math.min(y0, y);
				x1 = Math.max(x1, x);
				y1 = Math.max(y1, y);
			}
		}
		return x1 < 0 ? new int[]{0, 0, w, h} : new int[]{x0, y0, x1 - x0 + 1, y1 - y0 + 1};
	}

	private boolean button(boolean lit, boolean off, boolean chosen) {
		if (off) box(0, 0, w, h, alpha(s.base, 0x90), alpha(s.base, 0x90), alpha(0x475569, 0x70));
		else if (chosen) box(0, 0, w, h, alpha(s.deep, 0xf4), alpha(mix(s.deep, s.base, 0.35f), 0xf4), alpha(s.bright, 255));
		else if (lit) box(0, 0, w, h, over(s.raised, alpha(s.accent, 0x5c)), over(s.raised, alpha(s.accent, 0x34)), alpha(s.bright, 255));
		else box(0, 0, w, h, s.raised, s.panel, s.line);
		if (!off && h > unit(8)) for (int x = unit(1); x < w - unit(1); x++) for (int y = unit(1); y < unit(2); y++) put(x, y, alpha(0xffffff, lit || chosen ? 0x30 : 0x14));
		return true;
	}

	private boolean field(boolean lit) {
		box(0, 0, w, h, s.field, s.field, lit ? alpha(s.bright, 255) : s.line);
		return true;
	}

	private boolean handle(boolean lit) {
		// the words of the slider lie on it and have to stay readable
		box(0, 0, w, h, alpha(mix(s.deep, s.accent, lit ? 0.55f : 0.2f), 0xf4), alpha(mix(s.deep, s.base, lit ? 0f : 0.25f), 0xf4), alpha(lit ? mix(s.bright, 0xffffff, 0.5f) : s.bright, 255));
		// a grip
		int m = w / 2;
		for (int y = h * 3 / 10; y < h - h * 3 / 10; y++) for (int x = m - unit(1); x < m + unit(1); x++) put(x, y, x < m ? alpha(s.base, 0x70) : alpha(0xffffff, 0x50));
		return true;
	}

	private boolean check(boolean on, boolean lit) {
		scale(17, h);
		if (!on) return field(lit);
		box(0, 0, w, h, alpha(lit ? s.bright : s.accent, 255), alpha(lit ? s.accent : s.deep, 255), alpha(s.bright, 255));
		float t = Math.max(1f, w / 9f);
		stroke(w * 0.26f, h * 0.52f, w * 0.43f, h * 0.69f, t, 0xffffffff);
		stroke(w * 0.43f, h * 0.69f, w * 0.76f, h * 0.31f, t, 0xffffffff);
		return true;
	}

	private boolean cross(boolean lit) {
		scale(14, w);
		button(lit, false, false);
		int c = lit ? 0xffff8fa0 : 0xfff43f5e;
		float t = Math.max(1f, w / 10f);
		stroke(w * 0.32f, h * 0.32f, w * 0.68f, h * 0.68f, t, c);
		stroke(w * 0.68f, h * 0.32f, w * 0.32f, h * 0.68f, t, c);
		return true;
	}

	/** A line with round ends, smooth at its edge. */
	private void stroke(float x0, float y0, float x1, float y1, float thick, int c) {
		float dx = x1 - x0, dy = y1 - y0, l = dx * dx + dy * dy;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				float px = x + 0.5f - x0, py = y + 0.5f - y0, t = Math.max(0f, Math.min(1f, (px * dx + py * dy) / l));
				float d = (float) Math.hypot(px - dx * t, py - dy * t), a = Math.max(0f, Math.min(1f, thick / 2f + 0.5f - d));
				if (a > 0f) put(x, y, alpha(c, Math.round((c >>> 24) * a)));
			}
		}
	}

	private boolean tab(boolean chosen, boolean lit) {
		int e = unit(1), top = chosen ? 0 : unit(3);
		int face = chosen ? alpha(mix(s.base, 0x2a3a52, 0.3f), 0xf0) : alpha(s.base, lit ? 0xd8 : 0xa8), line = lit ? alpha(s.bright, 255) : chosen ? s.line : s.soft;
		for (int y = top; y < h; y++) {
			for (int x = 0; x < w; x++) {
				boolean side = x < e || x >= w - e, first = y < top + e;
				if (side && first) continue;
				put(x, y, side || first ? over(face, line) : face);
			}
		}
		if (chosen) for (int y = 0; y < unit(2); y++) for (int x = e; x < w - e; x++) put(x, y, alpha(lit ? s.bright : s.accent, 255));
		return true;
	}

	/** A bar as wide as the picture: lighter above, darker below. */
	private boolean bar(int top, int bottom) {
		int[] b = bounds(100);
		if (b[3] >= 5) scale(5, b[3]);
		int e = Math.max(1, Math.min(b[2], b[3]) / 5);
		for (int y = 0; y < b[3]; y++) {
			for (int x = 0; x < b[2]; x++) {
				if ((x < e || x >= b[2] - e) && (y < e || y >= b[3] - e)) continue;
				put(b[0] + x, b[1] + y, mix(top, bottom, b[3] < 2 ? 0f : y / (float) (b[3] - 1)));
			}
		}
		return true;
	}

	/** What a bar runs in. */
	private boolean track() {
		int[] b = bounds(60);
		int e = Math.max(1, b[3] / 5);
		for (int y = 0; y < b[3]; y++) {
			for (int x = 0; x < b[2]; x++) {
				boolean cx = x < e || x >= b[2] - e, cy = y < e || y >= b[3] - e;
				if (cx && cy) continue;
				put(b[0] + x, b[1] + y, cx || cy ? alpha(mix(s.accent, s.base, 0.55f), 0xb0) : alpha(mix(s.base, 0, 0.3f), 0xc8));
			}
		}
		return true;
	}

	private boolean panel(int face, int line) {
		int[] b = bounds(100);
		k = Math.max(1, Math.min(b[2], b[3]) / 90);
		box(b[0], b[1], b[2], b[3], over(face, 0x0affffff), face, line);
		return true;
	}

	private boolean toast(boolean system) {
		int[] b = bounds(100);
		k = Math.max(1, b[2] / 160);
		box(b[0], b[1], b[2], b[3], over(s.panel | 0xf0000000, 0x0affffff), s.panel | 0xf0000000, s.line);
		for (int y = unit(3); y < b[3] - unit(3); y++) for (int x = 0; x < unit(2); x++) put(b[0] + x, b[1] + y, alpha(s.accent, 255));
		// the sign on it stays
		if (system) for (int i = 0; i < in.length; i++) if (in[i] >>> 24 > 200 && spread(in[i]) > 110 && (in[i] & 255) < 110) out[i] = 0xfffbbf24;
		return true;
	}

	/** Everything the picture covers, in one colour. */
	private boolean shape(int c) {
		for (int i = 0; i < in.length; i++) out[i] = in[i] >>> 24 == 0 ? 0 : alpha(c, (c >>> 24) * Math.min(255, (in[i] >>> 24) + 15) / 255);
		return true;
	}

	/** Thin lines of the picture take the colour of the style, darker towards the bottom. */
	private boolean frame() {
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (in[y * w + x] >>> 24 != 0) out[y * w + x] = alpha(mix(s.bright, s.accent, y / (float) h), 0xc8);
		return true;
	}

	private boolean hotbar() {
		int face = alpha(s.base, Math.round(255 * (1f - s.clear) * 0.78f));
		box(0, 0, w, h, over(face, 0x10ffffff), face, s.line);
		int cell = unit(20), first = unit(1);
		for (int i = 1; i < 9; i++) for (int y = unit(4); y < h - unit(4); y++) for (int x = 0; x < unit(1); x++) put(first + i * cell - unit(1) / 2 + x, y, alpha(mix(s.accent, 0x64748b, 0.5f), 0x48));
		return true;
	}

	/** Only a frame with a little light in it: the chosen slot. */
	private boolean hollow(int line) {
		int[] b = bounds(100);
		int e = unit(1), t = e * 2;
		for (int y = 0; y < b[3]; y++) {
			for (int x = 0; x < b[2]; x++) {
				int d = Math.min(Math.min(x, b[2] - 1 - x), Math.min(y, b[3] - 1 - y));
				boolean corner = (x < e || x >= b[2] - e) && (y < e || y >= b[3] - e);
				if (corner) continue;
				put(b[0] + x, b[1] + y, d < e ? line : d < t ? alpha(s.accent, 0x90) : alpha(s.accent, 0x30));
			}
		}
		return true;
	}

	private boolean slot(int tint) {
		k = Math.max(1, Math.min(w, h) / 18);
		int[] b = bounds(100);
		box(b[0], b[1], b[2], b[3], tint < 0 ? s.slot : over(s.slot, alpha(tint, 0x38)), tint < 0 ? s.slot : over(s.slot, alpha(tint, 0x38)), tint < 0 ? s.slotLine : alpha(tint, 0xd0));
		return true;
	}

	/** The slot under the pointer. */
	private boolean glow(float a, boolean line) {
		int[] b = bounds(1);
		int e = Math.max(1, b[2] / 18);
		for (int y = 0; y < b[3]; y++) {
			for (int x = 0; x < b[2]; x++) {
				boolean cx = x < e || x >= b[2] - e, cy = y < e || y >= b[3] - e;
				if (cx && cy) continue;
				put(b[0] + x, b[1] + y, line && (cx || cy) ? alpha(s.bright, 0xd0) : alpha(s.accent, Math.round(255 * a)));
			}
		}
		return true;
	}

	/** Grip of a list in a window. */
	private boolean grip(boolean off) {
		k = Math.max(1, h / 15);
		if (off) box(0, 0, w, h, alpha(0x334155, 0x90), alpha(0x334155, 0x90), alpha(0x475569, 0x90));
		else handleLike();
		return true;
	}

	private void handleLike() {
		box(0, 0, w, h, alpha(s.accent, 255), alpha(s.deep, 255), alpha(s.bright, 255));
		int m = h / 2;
		for (int i = -1; i <= 1; i++) for (int x = w / 4; x < w - w / 4; x++) for (int y = 0; y < unit(1); y++) put(x, m + i * unit(2) + y, alpha(0xffffff, 0x70));
	}

	/** The frame of an advancement keeps its outline. */
	private boolean badge(boolean got) {
		int face = got ? alpha(mix(s.base, 0xf59e0b, 0.50f), 0xff) : alpha(mix(s.base, 0x3a5070, 0.45f), 0xff), line = got ? 0xfffcd34d : alpha(mix(s.bright, 0x64748b, 0.4f), 0xff);
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (in[y * w + x] >>> 24 > 100) out[y * w + x] = edge(x, y) ? line : face;
		return true;
	}

	private boolean edge(int x, int y) {
		return clear(x - 1, y) || clear(x + 1, y) || clear(x, y - 1) || clear(x, y + 1);
	}

	private boolean clear(int x, int y) {
		return x < 0 || y < 0 || x >= w || y >= h || in[y * w + x] >>> 24 < 100;
	}

	// ---------------------------------------------------------------- windows

	/** What a point of a window is. */
	private static final int NOTHING = 0, FACE = 1, HOLE = 2, SHADOW = 3, SHINE = 4, BLACK = 5, COLOUR = 6;

	/**
	 * A window of the game: a light face with a black outline and a bevel, slots sunk into it with a dark edge above and a white one
	 * below. The bevels go, the outline and the edges of the slots become thin lines.
	 */
	private boolean window() {
		return window(true);
	}

	/** @param slots whether there may be some; without them a grey area is a face that lies further back */
	private boolean window(boolean slots) {
		k = Math.max(1, Math.min(w, h) / 256);
		byte[] kind = new byte[in.length];
		for (int i = 0; i < in.length; i++) {
			int c = in[i];
			if (c >>> 24 < 16) continue;
			if (spread(c) > 26) {
				kind[i] = COLOUR;
				continue;
			}
			float l = light(c);
			kind[i] = (byte) (l > 0.93f ? SHINE : l > 0.70f ? FACE : l > 0.45f ? HOLE : l > 0.06f ? SHADOW : BLACK);
		}
		if (slots) {
			int face = 0, all = 0;
			for (byte b : kind) {
				if (b != NOTHING) all++;
				if (b == FACE) face++;
			}
			if (face < all / 12 && Math.min(w, h) >= 128) return false;
		}
		// 1: a slot or another sunk area, 2: the line around it
		byte[] sunk = new byte[in.length];
		if (slots) {
			areas(kind, HOLE, 12 * k, sunk);
			areas(kind, HOLE, 6 * k, 40 * k, sunk);
			areas(kind, HOLE, 40 * k, 6 * k, sunk);
			areas(kind, SHADOW, 12 * k, sunk);
			areas(kind, BLACK, 14 * k, sunk);
			areas(kind, COLOUR, 14 * k, sunk);
		}
		int back = alpha(mix(s.base, 0, 0.3f), s.panel >>> 24);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int i = y * w + x, a = in[i] >>> 24, c;
				if (kind[i] == NOTHING) continue;
				if (sunk[i] == 1) c = s.slot;
				else if (sunk[i] == 2) c = over(s.panel, s.slotLine);
				else c = switch (kind[i]) {
					case COLOUR -> muted(in[i]);
					case BLACK -> outer(kind, x, y) ? over(s.panel, clear(x, y - k) || clear(x - k, y - k) && clear(x + k, y - k) ? alpha(s.bright, 0xc0) : s.line) : s.panel;
					case FACE, SHINE -> s.panel;
					case HOLE -> slots ? alpha(mix(s.base, 0x94a3b8, 0.42f), 255) : back;
					default -> bevel(kind, x, y) ? s.panel : alpha(mix(s.base, 0x94a3b8, 0.28f), 255);
				};
				out[i] = a < 250 && c != 0 ? alpha(c, (c >>> 24) * a / 255) : c;
			}
		}
		return true;
	}

	private void areas(byte[] kind, int what, int least, byte[] sunk) {
		areas(kind, what, least, least, sunk);
	}

	/** Finds areas of one kind at least that wide and high, whatever thin lines hang on to them. */
	private void areas(byte[] kind, int what, int lw, int lh, byte[] sunk) {
		int[] sum = new int[(w + 1) * (h + 1)];
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + sum[(y + 1) * (w + 1) + x] - sum[y * (w + 1) + x] + (kind[y * w + x] == what ? 1 : 0);
		int[] cover = new int[(w + 1) * (h + 1)];
		for (int y = 0; y + lh <= h; y++) {
			for (int x = 0; x + lw <= w; x++) {
				if (sum[(y + lh) * (w + 1) + x + lw] - sum[y * (w + 1) + x + lw] - sum[(y + lh) * (w + 1) + x] + sum[y * (w + 1) + x] != lw * lh) continue;
				cover[y * (w + 1) + x]++;
				cover[y * (w + 1) + x + lw]--;
				cover[(y + lh) * (w + 1) + x]--;
				cover[(y + lh) * (w + 1) + x + lw]++;
			}
		}
		boolean[] area = new boolean[in.length], seen = new boolean[in.length];
		int[] above = new int[w];
		for (int y = 0; y < h; y++) {
			int run = 0;
			for (int x = 0; x < w; x++) {
				run += cover[y * (w + 1) + x];
				above[x] += run;
				area[y * w + x] = above[x] > 0;
			}
		}
		int[] stack = new int[in.length];
		for (int at = 0; at < in.length; at++) {
			if (!area[at] || seen[at] || sunk[at] != 0) continue;
			int top = 0, x0 = w, y0 = h, x1 = 0, y1 = 0;
			stack[top++] = at;
			seen[at] = true;
			for (int from = 0; from < top; from++) {
				int i = stack[from], x = i % w, y = i / w;
				x0 = Math.min(x0, x);
				x1 = Math.max(x1, x);
				y0 = Math.min(y0, y);
				y1 = Math.max(y1, y);
				if (x > 0 && area[i - 1] && !seen[i - 1]) seen[stack[top++] = i - 1] = true;
				if (x < w - 1 && area[i + 1] && !seen[i + 1]) seen[stack[top++] = i + 1] = true;
				if (y > 0 && area[i - w] && !seen[i - w]) seen[stack[top++] = i - w] = true;
				if (y < h - 1 && area[i + w] && !seen[i + w]) seen[stack[top++] = i + w] = true;
			}
			boolean box = top > (x1 - x0 + 1) * (y1 - y0 + 1) * 0.7f;
			if (box) {
				for (int y = y0 - k; y <= y1 + k; y++) {
					for (int x = x0 - k; x <= x1 + k; x++) {
						if (x < 0 || y < 0 || x >= w || y >= h) continue;
						boolean inside = x >= x0 && x <= x1 && y >= y0 && y <= y1, corner = (x < x0 || x > x1) && (y < y0 || y > y1);
						int i = y * w + x;
						if (inside) {
							// a picture lies in it
							if (kind[i] != COLOUR || what == COLOUR) sunk[i] = 1;
						}
						else if (sunk[i] != 1 && kind[i] != NOTHING) sunk[i] = (byte) (corner ? 0 : 2);
						if (corner && sunk[i] == 0 && kind[i] != NOTHING && kind[i] != COLOUR) kind[i] = FACE;
					}
				}
			} else for (int n = 0; n < top; n++) sunk[stack[n]] = 1;
		}
	}

	/** A black point at the outline of the window. */
	private boolean outer(byte[] kind, int x, int y) {
		for (int j = y - k; j <= y + k; j++) for (int i = x - k; i <= x + k; i++) if (i < 0 || j < 0 || i >= w || j >= h || kind[j * w + i] == NOTHING) return true;
		return false;
	}

	/** Dark grey next to the outline: the lower bevel. */
	private boolean bevel(byte[] kind, int x, int y) {
		for (int j = Math.max(0, y - 3 * k); j <= Math.min(h - 1, y + 3 * k); j++) for (int i = Math.max(0, x - 3 * k); i <= Math.min(w - 1, x + 3 * k); i++) if (kind[j * w + i] == BLACK && outer(kind, i, j)) return true;
		return false;
	}

	/** A coloured part of a window, a little calmer. */
	private int muted(int c) {
		return alpha(mix(c, s.base, 0.22f), c >>> 24);
	}

	// ---------------------------------------------------------------- pictures on something

	/** Arrows, flames and crosses the game keeps on a piece of its grey window: the piece goes. */
	private boolean progress() {
		for (int i = 0; i < in.length; i++) {
			int c = in[i];
			if (c >>> 24 < 16) continue;
			float l = light(c);
			if (spread(c) > 26) out[i] = c;
			else if (l > 0.93f) out[i] = alpha(s.bright, 255);
			else if (l > 0.70f) out[i] = 0;
			else out[i] = alpha(mix(s.base, 0x94a3b8, l > 0.45f ? 0.42f : 0.28f), 255);
		}
		return true;
	}

	/** What a button shows on the game's button, on a button of the style. */
	private boolean iconButton(boolean lit, boolean off, boolean chosen) {
		// the ground is the colour there is most of next to the edge
		int[] table = new int[4096], sample = new int[4096];
		int most = 0, ring = Math.max(1, Math.min(w, h) / 9);
		for (int i = 0; i < in.length; i++) {
			if (in[i] >>> 24 < 200 || light(in[i]) < 0.1f) continue;
			int x = i % w, y = i / w, d = Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y));
			if (d < ring || d > ring * 2) continue;
			int q = (in[i] >> 20 & 15) << 8 | (in[i] >> 12 & 15) << 4 | in[i] >> 4 & 15;
			sample[q] = in[i];
			if (++table[q] > table[most]) most = q;
		}
		int ground = sample[most];
		button(lit, off, chosen);
		for (int y = ring; y < h - ring; y++) {
			for (int x = ring; x < w - ring; x++) {
				int i = y * w + x, c = in[i];
				if (c >>> 24 < 30 || apart(c, ground) < 46) continue;
				// what is left of the bevel next to the edge
				int d = Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y));
				if (d <= ring + Math.max(0, Math.min(w, h) / 18 - 1) && Math.abs(spread(c) - spread(ground)) < 24 && bevelled(x, y)) continue;
				out[i] = over(out[i], off ? alpha(mix(c, s.base, 0.45f), c >>> 24) : c);
			}
		}
		return true;
	}

	/** The places of a recipe: a button with thin lines on it. */
	private boolean overlay(boolean lit, boolean off) {
		button(lit, off, false);
		int in3 = Math.max(3, Math.min(w, h) / 7);
		for (int y = in3; y < h - in3; y++) for (int x = in3; x < w - in3; x++) if (light(in[y * w + x]) < 0.33f) out[y * w + x] = over(out[y * w + x], alpha(off ? 0xf43f5e : s.bright, 0x80));
		return true;
	}

	/** Goes on along the edge as the bevel of a button does. */
	private boolean bevelled(int x, int y) {
		int same = 0;
		boolean flat = Math.min(y, h - 1 - y) <= Math.min(x, w - 1 - x);
		for (int n = -3; n <= 3; n++) {
			int i = flat ? x + n : x, j = flat ? y : y + n;
			if (i >= 0 && j >= 0 && i < w && j < h && apart(in[j * w + i], in[y * w + x]) < 20) same++;
		}
		return same >= 6;
	}

	/** Bevelled grey arrows and signs: light in the colour of the style. */
	private boolean arrow(boolean lit) {
		for (int i = 0; i < in.length; i++) {
			int c = in[i], a = c >>> 24;
			if (a == 0) continue;
			float l = light(c);
			out[i] = l < 0.12f ? alpha(s.base, a * 3 / 4) : alpha(lit ? mix(s.accent, 0xffffff, l * 0.75f) : mix(mix(s.accent, 0x64748b, 0.5f), 0xe2e8f0, l), a);
		}
		return true;
	}

	/** Outlines of what belongs into an empty slot: drawn for a light slot, lighter on a dark one. */
	private boolean ghost() {
		for (int i = 0; i < in.length; i++) if (in[i] >>> 24 != 0) out[i] = alpha(mix(s.accent, 0x94a3b8, 0.6f), Math.min(150, (in[i] >>> 24) * 3 / 5 + 20));
		return true;
	}

	/** Greys become the blue greys of the style. */
	private boolean recolour() {
		for (int i = 0; i < in.length; i++) {
			int c = in[i], a = c >>> 24;
			if (a == 0) continue;
			float l = light(c);
			out[i] = spread(c) > 60 ? c : alpha(l > 0.4f ? mix(s.accent, s.bright, (l - 0.4f) / 0.6f) : mix(mix(s.base, 0, 0.3f), s.deep, l / 0.4f), a);
		}
		return true;
	}

	/** Hearts, food and armour: two clear shades instead of many, a blue outline instead of a black one. */
	private boolean flat(int hue) {
		for (int i = 0; i < in.length; i++) {
			int c = in[i], a = c >>> 24;
			if (a == 0) continue;
			float l = light(c);
			int sp = spread(c);
			if (l < 0.13f) out[i] = alpha(mix(s.base, s.accent, 0.12f), a);
			else if (sp < 30) out[i] = alpha(l > 0.8f ? 0xf1f5f9 : l > 0.5f ? 0xb6c4d8 : l > 0.3f ? 0x7488a4 : 0x33435a, a);
			else {
				// the same hue, clean and bright
				if (hue != 0) c = hue;
				int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
				float v = l > 0.62f ? 1f : l > 0.28f ? 0.95f : 0.66f, deep = l > 0.62f ? 0.45f : 0.78f;
				int o = 0;
				for (int sh = 16; sh >= 0; sh -= 8) {
					float t = (float) ((c >> sh & 255) - min) / (max - min);
					o |= Math.round(255 * v * (1f - deep + deep * t)) << sh;
				}
				out[i] = alpha(o, a);
			}
		}
		return true;
	}

	/** The bar of a boss: flat, in its own colour; the notches stay. */
	private boolean boss(String n) {
		if (n.startsWith("notched")) {
			for (int i = 0; i < in.length; i++) if (in[i] >>> 24 != 0) out[i] = alpha(s.base, in[i] >>> 24);
			return true;
		}
		if (n.endsWith("background")) return track();
		long r = 0, g = 0, b = 0;
		int c = 0;
		for (int p : in) {
			if (p >>> 24 < 100) continue;
			r += p >> 16 & 255;
			g += p >> 8 & 255;
			b += p & 255;
			c++;
		}
		if (c == 0) return false;
		int own = (int) (r / c) << 16 | (int) (g / c) << 8 | (int) (b / c);
		float up = 255f / Math.max(1, Math.max(own >> 16 & 255, Math.max(own >> 8 & 255, own & 255)));
		own = Math.min(255, Math.round((own >> 16 & 255) * up)) << 16 | Math.min(255, Math.round((own >> 8 & 255) * up)) << 8 | Math.min(255, Math.round((own & 255) * up));
		return bar(alpha(mix(own, 0xffffff, 0.35f), 255), alpha(mix(own, 0, 0.12f), 255));
	}
}
