package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The keys one plays with, lit while they are held, and how often one clicks: for videos and for practice. */
public final class KeysPanel {
	private static final int KEY = 18, GAP = 2, W = KEY * 3 + GAP * 2, H = KEY * 3 + GAP * 3 + 9;
	/** Forward, left, back, right, attack, use, jump. */
	private static final float[] LIT = new float[7];
	private static final boolean[] DOWN = new boolean[7];
	/** Times of the last clicks of both buttons. */
	private static final long[][] CLICKS = new long[2][32];
	private static final int[] NEXT = new int[2];
	private static final String[] SHOWN = {"0", "0"};
	private static final int[] RATE = new int[2];
	private static long last;

	private KeysPanel() {
	}

	private static KeyMapping key(Options o, int i) {
		return switch (i) {
			case 0 -> o.keyUp;
			case 1 -> o.keyLeft;
			case 2 -> o.keyDown;
			case 3 -> o.keyRight;
			case 4 -> o.keyAttack;
			case 5 -> o.keyUse;
			default -> o.keyJump;
		};
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (!NitrogeniumConfig.get().keysHud) return;
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		for (int i = 0; i < 7; i++) {
			boolean down = key(client.options, i).isDown();
			if (down && !DOWN[i] && (i == 4 || i == 5)) {
				int b = i - 4;
				CLICKS[b][NEXT[b]] = now;
				NEXT[b] = (NEXT[b] + 1) % CLICKS[b].length;
			}
			DOWN[i] = down;
			LIT[i] = CryoTheme.approach(LIT[i], down ? 1f : 0f, down ? 40f : 14f, dt);
		}
		int h = HudLayout.scaled(H);
		HudLayout.begin(c, HudLayout.Panel.KEYS, c.guiWidth() - HudLayout.scaled(W) - 4, c.guiHeight() - h - HudLayout.up(HudLayout.Panel.KEYS, 4, h), W, H);
		Font font = client.font;
		pad(c, font, 0, KEY + GAP, 0, KEY, KEY, name(client.options.keyUp));
		pad(c, font, 1, 0, KEY + GAP, KEY, KEY, name(client.options.keyLeft));
		pad(c, font, 2, KEY + GAP, KEY + GAP, KEY, KEY, name(client.options.keyDown));
		pad(c, font, 3, (KEY + GAP) * 2, KEY + GAP, KEY, KEY, name(client.options.keyRight));
		int half = (W - GAP) / 2;
		for (int b = 0; b < 2; b++) {
			int n = 0;
			for (long t : CLICKS[b]) if (t != 0 && now - t < 1_000_000_000L) n++;
			if (n != RATE[b]) {
				RATE[b] = n;
				SHOWN[b] = Integer.toString(n);
			}
			pad(c, font, 4 + b, b * (half + GAP), (KEY + GAP) * 2, half, KEY, SHOWN[b]);
		}
		pad(c, font, 6, 0, (KEY + GAP) * 3, W, 9, null);
		HudLayout.end(c);
	}

	private static String name(KeyMapping k) {
		String s = k.getTranslatedKeyMessage().getString();
		return s.length() > 2 ? s.substring(0, 1) : s;
	}

	private static void pad(GuiGraphicsExtractor c, Font font, int i, int x, int y, int w, int h, String text) {
		float lit = LIT[i];
		int down = Math.round(lit);
		CryoTheme.glass(c, x, y, w, h, CryoTheme.lerpColor(HudLayout.bg(0x9C000000 | Theme.base()), 0xD0000000 | Theme.accent(), lit), CryoTheme.lerpColor(0x50000000 | Theme.accent(), 0xFF000000 | Theme.bright(), lit));
		if (text == null) c.fill(x + w / 2 - 9, y + h / 2, x + w / 2 + 9, y + h / 2 + 1, CryoTheme.lerpColor(0xFFB9D7EC, 0xFF06121C, lit));
		else Ui.text(c, font, text, x + (w - font.width(text) + 1) / 2, y + (h - 8) / 2 + down, CryoTheme.lerpColor(0xFFE6F2FF, 0xFF06121C, lit), lit < 0.5f);
	}
}
