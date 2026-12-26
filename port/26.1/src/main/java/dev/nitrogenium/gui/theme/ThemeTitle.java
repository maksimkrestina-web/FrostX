package dev.nitrogenium.gui.theme;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

/** What lies between the panorama and the buttons of the first screen: dusk, northern lights, snow, and a pane under the buttons. */
public final class ThemeTitle {
	private static final int FLAKES = 70, STEP = 5;
	private static final float[] X = new float[FLAKES], Y = new float[FLAKES], SPEED = new float[FLAKES];

	static {
		java.util.Random r = new java.util.Random(7);
		for (int i = 0; i < FLAKES; i++) {
			X[i] = r.nextFloat();
			Y[i] = r.nextFloat();
			SPEED[i] = 0.35f + r.nextFloat() * 0.65f;
		}
	}

	private ThemeTitle() {
	}

	public static void draw(GuiGraphicsExtractor g, Screen screen, int w, int h) {
		int base = Theme.base(), accent = Theme.accent(), bright = Theme.bright();
		float t = (System.nanoTime() / 1_000_000L % 10_000_000L) / 1000f;
		g.fillGradient(0, 0, w, h / 2, 0xb0000000 | base, 0x48000000 | base);
		g.fillGradient(0, h / 2, w, h, 0x48000000 | base, 0xd8000000 | base);
		// curtains of light, each strip a little higher or lower than the one beside it
		for (int layer = 0; layer < 2; layer++) {
			int c = layer == 0 ? accent : bright;
			for (int x = 0; x < w; x += STEP) {
				float u = x / (float) w * 7f, s = layer * 2.1f;
				float wave = (float) (Math.sin(u * 0.9 + t * 0.21 + s) + 0.6 * Math.sin(u * 2.3 - t * 0.13 + s * 2) + 0.3 * Math.sin(u * 5.1 + t * 0.37));
				float light = (float) (0.55 + 0.45 * Math.sin(u * 3.7 + t * 0.5 + s) * Math.sin(u * 1.1 - t * 0.17));
				int top = Math.round(h * (0.05f + layer * 0.05f) + wave * h * 0.035f), low = Math.round(top + h * (0.26f + 0.05f * wave));
				int a = Math.round((layer == 0 ? 52 : 30) * light);
				if (a < 3) continue;
				int mid = top + (low - top) / 3;
				g.fillGradient(x, Math.max(0, top), x + STEP, mid, c, a << 24 | c);
				g.fillGradient(x, mid, x + STEP, low, a << 24 | c, c);
			}
		}
		for (int i = 0; i < FLAKES; i++) {
			float y = (Y[i] + t * 0.022f * SPEED[i]) % 1f, x = (X[i] + (float) Math.sin(t * 0.4f * SPEED[i] + i) * 0.012f + 1f) % 1f;
			int size = SPEED[i] > 0.8f ? 2 : 1, a = Math.round(150 * SPEED[i] * Math.min(1f, Math.min(y, 1f - y) * 6f));
			if (a > 4) g.fill((int) (x * w), (int) (y * h), (int) (x * w) + size, (int) (y * h) + size, a << 24 | 0xe2f3ff);
		}
		pane(g, screen, w);
	}

	/** A pane of ice under the column of buttons, wherever other mods put theirs. */
	private static void pane(GuiGraphicsExtractor g, Screen screen, int w) {
		int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = 0, y1 = 0;
		float alpha = 0f;
		for (GuiEventListener e : screen.children()) {
			if (!(e instanceof AbstractWidget b) || !Ui.shown(b) || b.getHeight() < 16 || b.getX() + b.getWidth() < w / 2 - 130 || b.getX() > w / 2 + 130) continue;
			x0 = Math.min(x0, b.getX());
			y0 = Math.min(y0, b.getY());
			x1 = Math.max(x1, b.getX() + b.getWidth());
			y1 = Math.max(y1, b.getY() + b.getHeight());
			alpha = 1f;
		}
		if (alpha == 0f) return;
		int p = 9;
		CryoTheme.glass(g, x0 - p, y0 - p, x1 - x0 + p * 2, y1 - y0 + p * 2, 0x78000000 | Theme.base(), 0x70000000 | Theme.accent());
	}
}
