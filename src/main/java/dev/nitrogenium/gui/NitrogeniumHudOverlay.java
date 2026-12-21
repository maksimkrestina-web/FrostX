package dev.nitrogenium.gui;

import net.minecraft.client.resource.language.I18n;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.governor.NitrogeniumRuntime;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.hud.Temperatures;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.chunk.ChunkBuilder;

import static dev.nitrogenium.gui.cryo.CryoTheme.*;

/**
 * CryoGlass telemetry card: big FPS, 1% low, frame time, active 3D scale, chunk upload/build
 * queues and a live 60-frame bar graph (green &lt;16 ms, yellow 16-33 ms, red &gt;33 ms).
 * Strings are rebuilt four times per second; the graph reads the frame history without allocating.
 */
public final class NitrogeniumHudOverlay {
	private static final int GRAPH_FRAMES = 60;
	private static final int BAR_W = 2;
	private static final int PAD = 5;

	private static final float[] frames = new float[GRAPH_FRAMES];
	private static long lastBuild;
	private static String fpsText = "0";
	private static String line1 = "";
	private static String line2 = "";
	private static String line3 = "";
	private static int fpsColor = EMERALD;
	private static net.minecraft.text.Text tempText;
	private static net.minecraft.text.OrderedText tempOrdered;
	private static int line1W, line2W, line3W, tempW, fpsW;

	private NitrogeniumHudOverlay() {
	}

	/** Area taken at the top of the screen in the last frame (x0, x1, bottom), for other panels. */
	public static int topX0, topX1, topBottom;

	public static void render(DrawContext c, RenderTickCounter tickCounter) {
		HudLayout.newFrame();
		dev.nitrogenium.gui.hud.HudHistory.tick();
		topBottom = 0;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.telemetryHud) return;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.options.hudHidden) return;

		long now = System.currentTimeMillis();
		if (now - lastBuild >= 250L) {
			lastBuild = now;
			rebuild(client, cfg);
			measure(client.textRenderer);
		}

		TextRenderer tr = client.textRenderer;
		boolean bigFps = cfg.hudShowFps;
		int headLines = (cfg.hudShowFrameLine ? 1 : 0) + (cfg.hudShowChunkLine ? 1 : 0);
		boolean temps = cfg.hudShowTemperature && tempText != null;
		int graphW = GRAPH_FRAMES * BAR_W;
		int graphH = 18;

		int headTextX = bigFps ? 34 : 0;
		int textW = 0;
		if (cfg.hudShowFrameLine) textW = Math.max(textW, line1W);
		if (cfg.hudShowChunkLine) textW = Math.max(textW, line2W);
		int contentW = headTextX + textW;
		if (cfg.hudShowGraph) contentW = Math.max(contentW, graphW);
		if (cfg.hudShowDiagnostics) contentW = Math.max(contentW, line3W);
		if (temps) contentW = Math.max(contentW, tempW);
		if (contentW == 0) contentW = fpsW * 2;
		int headH = Math.max(bigFps ? 14 : 0, headLines * 9);
		int h = PAD;
		int headY = h;
		h += headH;
		int graphY = -1;
		if (cfg.hudShowGraph) {
			if (headH > 0) h += 3;
			graphY = h;
			h += graphH;
		}
		int diagY = -1;
		if (cfg.hudShowDiagnostics) {
			h += 3;
			diagY = h;
			h += 9;
		}
		int tempY = -1;
		if (temps) {
			h += 3;
			tempY = h;
			h += 9;
		}
		h += PAD;
		int w = contentW + PAD * 2;

		int sw = c.getScaledWindowWidth();
		int sh = c.getScaledWindowHeight();
		int pw = HudLayout.scaled(w);
		int ph = HudLayout.scaled(h);
		int margin = 4;
		int defX = switch (cfg.hudPosition) {
			case TOP_LEFT, BOTTOM_LEFT -> margin;
			case TOP_RIGHT, BOTTOM_RIGHT -> sw - pw - margin;
		};
		int defY = switch (cfg.hudPosition) {
			case TOP_LEFT, TOP_RIGHT -> margin;
			case BOTTOM_LEFT, BOTTOM_RIGHT -> sh - ph - margin - 24; // above the hotbar
		};
		int[] at = HudLayout.begin(c, HudLayout.Panel.TELEMETRY, defX, defY, w, h);
		if (at[1] < sh / 2 && !HudLayout.isCustom(HudLayout.Panel.TELEMETRY)) {
			topX0 = at[0];
			topX1 = at[0] + pw;
			topBottom = at[1] + ph;
		}

		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0xB30B1017), HudLayout.border(BORDER));
		c.fill(1, 0, w - 1, 1, alpha(fpsColor, 0xCC));

		if (bigFps) {
			var m = c.getMatrices();
			m.pushMatrix();
			m.translate(PAD, headY);
			m.scale(1.6f, 1.6f);
			c.drawText(tr, fpsText, 0, 0, fpsColor, true);
			m.popMatrix();
		}
		int ty = headY + (headH - headLines * 9) / 2;
		if (cfg.hudShowFrameLine) {
			c.drawText(tr, line1, PAD + headTextX, ty, TEXT, false);
			ty += 9;
		}
		if (cfg.hudShowChunkLine) {
			c.drawText(tr, line2, PAD + headTextX, ty, TEXT_DIM, false);
		}

		if (graphY >= 0) {
			int gx = PAD;
			int gy = graphY;
			c.fill(gx, gy, gx + graphW, gy + graphH, 0x40000000);
			float targetMs = 1000f / Math.max(10, cfg.targetFps);
			int targetY = gy + graphH - (int) (Math.min(1f, targetMs / 50f) * graphH);
			c.fill(gx, targetY, gx + graphW, targetY + 1, 0x557DD3FC);
			int n = PerformanceGovernor.get().copyRecentFrames(frames);
			int start = GRAPH_FRAMES - n;
			for (int i = 0; i < n; i++) {
				float ms = frames[i];
				int barH = Math.max(1, (int) (Math.min(1f, ms / 50f) * graphH));
				int col = ms < 16.7f ? EMERALD : ms < 33.4f ? YELLOW : ROSE;
				int bx = gx + (start + i) * BAR_W;
				c.fill(bx, gy + graphH - barH, bx + BAR_W - 1, gy + graphH, alpha(col, 0xD9));
			}
		}
		if (diagY >= 0) c.drawText(tr, line3, PAD, diagY, TEXT_MUTED, false);
		if (tempY >= 0 && tempOrdered != null) c.drawText(tr, tempOrdered, PAD, tempY, TEXT, false);
		HudLayout.end(c);
	}

	private static void measure(TextRenderer tr) {
		line1W = tr.getWidth(line1);
		line2W = tr.getWidth(line2);
		line3W = tr.getWidth(line3);
		fpsW = tr.getWidth(fpsText);
		tempOrdered = tempText != null ? tempText.asOrderedText() : null;
		tempW = tempOrdered != null ? tr.getWidth(tempOrdered) : 0;
	}

	private static String ms(float v) {
		return Math.round(v * 10f) / 10f + "";
	}

	private static void rebuild(MinecraftClient client, NitrogeniumConfig cfg) {
		PerformanceGovernor gov = PerformanceGovernor.get();
		float fps = gov.hudFps();
		fpsText = Integer.toString(Math.round(fps));
		float ratio = fps / Math.max(1, cfg.targetFps);
		fpsColor = ratio >= 0.95f ? EMERALD : ratio >= 0.7f ? YELLOW : ROSE;

		int scale = (int) Math.round(NitrogeniumRuntime.activeRenderScale() * 100.0);
		line1 = I18n.translate("nitrogenium.hud.line1", Math.round(gov.hudOnePercentLowFps()),
				Math.round(gov.hudPointOnePercentLowFps()), ms(gov.hudFrameMs()), scale);

		int upload = 0;
		int build = 0;
		WorldRenderer wr = client.worldRenderer;
		if (wr != null && client.world != null) {
			ChunkBuilder builder = wr.getChunkBuilder();
			if (builder != null) {
				upload = builder.getChunksToUpload();
				build = builder.getScheduledTaskCount();
			}
		}
		line2 = I18n.translate("nitrogenium.hud.line2", upload, build, EnvironmentDetector.get().backend().displayName())
				+ (gov.level() > 0 ? I18n.translate("nitrogenium.hud.governor", gov.cpuLevel(), gov.gpuLevel(),
						I18n.translate("nitrogenium.governor.bottleneck." + gov.bottleneck())) : "");

		int submitted = FaceCulling.lastSubmittedQuads();
		int culled = FaceCulling.lastCulledQuads();
		int pct = submitted + culled > 0 ? Math.round(100f * culled / (submitted + culled)) : 0;
		tempText = Temperatures.line(dev.nitrogenium.gui.hud.HudLayout.editing);
		line3 = I18n.translate("nitrogenium.hud.line3", ms(FrameProfiler.smoothed(FrameProfiler.CULL)),
				ms(FrameProfiler.smoothed(FrameProfiler.CHUNKS)), ms(FrameProfiler.smoothed(FrameProfiler.DRAW)), pct,
				dev.nitrogenium.render.region.RegionRenderer.lastDrawCalls(),
				dev.nitrogenium.render.cull.OcclusionCuller.lastEntitiesHidden(),
				dev.nitrogenium.render.cull.OcclusionCuller.lastBlockEntitiesHidden());
	}
}
