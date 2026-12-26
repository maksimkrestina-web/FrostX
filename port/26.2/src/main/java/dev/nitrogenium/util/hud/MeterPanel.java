package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.governor.Frames;
import dev.nitrogenium.governor.Pace;
import dev.nitrogenium.governor.Phases;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Card;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.hud.Temperatures;
import dev.nitrogenium.render.scale.RenderScaler;
import dev.nitrogenium.terrain.Terrain;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * How fast the game runs: frames per second, the slowest of them, a graph of the last sixty, and for the curious what the engine of
 * the world does. The numbers are made four times a second; the graph is drawn from the times as they come.
 */
public final class MeterPanel {
	private static final int FRAMES = 60, STEP = 2, HIGH = 18;
	private static final Card CARD = new Card(HudLayout.Panel.TELEMETRY);
	private static final float[] TIMES = new float[FRAMES];
	private static long looked;
	private static String fps = "", first = "", second = "";
	private static int color, fpsW, head;

	private MeterPanel() {
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		long now = System.currentTimeMillis();
		if (cfg.telemetryHud && now - looked >= 250) {
			looked = now;
			fill(cfg, client.font);
			CARD.done(client.font);
		}
		if (!CARD.step(cfg.telemetryHud)) return;
		int w = HudLayout.scaled(CARD.width()), h = HudLayout.scaled(CARD.height());
		boolean right = cfg.hudPosition == NitrogeniumConfig.HudPosition.TOP_RIGHT || cfg.hudPosition == NitrogeniumConfig.HudPosition.BOTTOM_RIGHT;
		boolean low = cfg.hudPosition == NitrogeniumConfig.HudPosition.BOTTOM_LEFT || cfg.hudPosition == NitrogeniumConfig.HudPosition.BOTTOM_RIGHT;
		// at the bottom above the bar of items
		CARD.draw(c, client.font, right ? c.guiWidth() - w - 4 : 4, low ? c.guiHeight() - h - 28 : HudLayout.down(HudLayout.Panel.TELEMETRY, right, 4, h));
	}

	private static String ms(float v) {
		return Math.round(v * 10f) / 10f + "";
	}

	private static void fill(NitrogeniumConfig cfg, Font font) {
		float now = Frames.fps(), part = now / Math.max(1, cfg.targetFps);
		fps = Integer.toString(Math.round(now));
		color = part >= 0.95f ? CryoTheme.EMERALD : part >= 0.7f ? CryoTheme.YELLOW : CryoTheme.ROSE;
		int scale = (int) Math.round(RenderScaler.scale() * 100.0);
		first = Component.translatable("nitrogenium.meter.frame", ms(Frames.ms())).getString() + (scale == 100 ? "" : "  3D " + scale + "%");
		second = Component.translatable("nitrogenium.meter.low", Math.round(Frames.low1()), Math.round(Frames.low01())).getString();
		fpsW = cfg.hudShowFps ? font.width(fps) * 2 + 6 : 0;
		head = cfg.hudShowFps || cfg.hudShowFrameLine ? 17 : 0;
		int w = fpsW + (cfg.hudShowFrameLine ? Math.max(font.width(first), font.width(second)) : 0);
		int h = head + (cfg.hudShowGraph ? HIGH + (head > 0 ? 3 : 0) : 0);
		CARD.clear();
		if (h > 0) CARD.top(Math.max(w, cfg.hudShowGraph ? FRAMES * STEP : 0), h, MeterPanel::top);
		Engine engine = Terrain.engine();
		if (cfg.hudShowChunkLine) {
			CARD.line(Glyph.GEM, CryoTheme.ICE, Component.translatable("nitrogenium.hud.line2", engine == null ? 0 : engine.working(), engine == null ? 0 : (int) (engine.bytes()[1] >> 20),
					EnvironmentDetector.get().backend().displayName()));
			if (Pace.cpu() + Pace.gpu() > 0) CARD.line(Glyph.DOWN, CryoTheme.AMBER, Component.translatable("nitrogenium.hud.governor", Pace.cpu(), Pace.gpu(), Component.translatable("nitrogenium.governor.bottleneck." + Pace.brake())));
		}
		if (cfg.hudShowDiagnostics) {
			int hidden = engine == null || engine.visibleSections() == 0 ? 0 : Math.round(100f - 100f * engine.sections() / engine.visibleSections());
			CARD.line(Glyph.SEARCH, CryoTheme.TEXT_DIM, Component.translatable("nitrogenium.hud.line3", ms(engine == null ? 0f : engine.searchNanos / 1e6f), ms(Phases.smooth(Phases.CHUNKS)), ms(Phases.smooth(Phases.DRAW)),
					hidden, engine == null ? 0 : engine.calls(), Hidden.entities(), Hidden.blockEntities()));
		}
		Component heat = cfg.hudShowTemperature ? Temperatures.line(HudLayout.editing) : null;
		if (heat != null) CARD.line(Glyph.THERMO, CryoTheme.AMBER, heat);
		if (CARD.isEmpty()) CARD.line(Glyph.CHART, color, Component.literal(fps + " FPS"));
	}

	private static void top(GuiGraphicsExtractor c, Font font, int w, float there) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.hudShowFps) {
			Ui.push(c);
			Ui.grow(c, 2f, 2f);
			Ui.text(c, font, fps, 0, 0, CryoTheme.fade(color, there), true);
			Ui.pop(c);
		}
		if (cfg.hudShowFrameLine) {
			Ui.text(c, font, first, fpsW, 0, CryoTheme.fade(CryoTheme.TEXT, there), true);
			Ui.text(c, font, second, fpsW, 9, CryoTheme.fade(CryoTheme.TEXT_DIM, there), true);
		}
		if (!cfg.hudShowGraph) return;
		int y = head > 0 ? head + 3 : 0, n = Frames.recent(TIMES), x0 = (FRAMES - n) * STEP;
		float aim = 1000f / Math.max(10, cfg.targetFps), most = Math.max(50f, aim * 2f);
		c.fill(0, y, FRAMES * STEP, y + HIGH, CryoTheme.fade(0x38000000, there));
		// bars of the same height and colour next to each other are one
		for (int i = 0; i < n; ) {
			int h = high(TIMES[i], most), col = hue(TIMES[i], aim), j = i + 1;
			while (j < n && high(TIMES[j], most) == h && hue(TIMES[j], aim) == col) j++;
			c.fill(x0 + i * STEP, y + HIGH - h + 1, x0 + j * STEP, y + HIGH, CryoTheme.fade(CryoTheme.alpha(col, 0x58), there));
			c.fill(x0 + i * STEP, y + HIGH - h, x0 + j * STEP, y + HIGH - h + 1, CryoTheme.fade(col, there));
			i = j;
		}
		int line = y + HIGH - high(aim, most);
		c.fill(0, line, FRAMES * STEP, line + 1, CryoTheme.fade(0x50FFFFFF, there));
	}

	private static int high(float ms, float most) {
		return Math.max(1, Math.round(Math.min(1f, ms / most) * HIGH));
	}

	private static int hue(float ms, float aim) {
		return ms < aim * 1.15f ? CryoTheme.EMERALD : ms < aim * 2.2f ? CryoTheme.YELLOW : CryoTheme.ROSE;
	}

	public static void reset() {
		CARD.forget();
	}
}
