package dev.nitrogenium.gui;

import net.minecraft.client.resource.language.I18n;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.governor.NitrogeniumRuntime;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.gui.cryo.CryoTheme;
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

	private NitrogeniumHudOverlay() {
	}

	/** Area taken at the top of the screen in the last frame (x0, x1, bottom), for other panels. */
	public static int topX0, topX1, topBottom;

	public static void render(DrawContext c, RenderTickCounter tickCounter) {
		topBottom = 0;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.telemetryHud) return;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.options.hudHidden) return;

		long now = System.currentTimeMillis();
		if (now - lastBuild >= 250L) {
			lastBuild = now;
			rebuild(client, cfg);
		}

		TextRenderer tr = client.textRenderer;
		int graphW = GRAPH_FRAMES * BAR_W;
		int graphH = 18;
		int textW = Math.max(Math.max(tr.getWidth(line1), tr.getWidth(line2)), tr.getWidth(line3) - 34);
		int w = Math.max(graphW, 36 + textW) + PAD * 2;
		int h = PAD + 16 + 2 + graphH + 2 + 9 + PAD;

		int sw = c.getScaledWindowWidth();
		int sh = c.getScaledWindowHeight();
		int margin = 4;
		int x = switch (cfg.hudPosition) {
			case TOP_LEFT, BOTTOM_LEFT -> margin;
			case TOP_RIGHT, BOTTOM_RIGHT -> sw - w - margin;
		};
		int y = switch (cfg.hudPosition) {
			case TOP_LEFT, TOP_RIGHT -> margin;
			case BOTTOM_LEFT, BOTTOM_RIGHT -> sh - h - margin - 24; // above the hotbar
		};

		if (y < sh / 2) {
			topX0 = x;
			topX1 = x + w;
			topBottom = y + h;
		}
		CryoTheme.glass(c, x, y, w, h, 0xB30B1017, BORDER);
		c.fill(x + 1, y, x + w - 1, y + 1, alpha(fpsColor, 0xCC));

		// big FPS number (1.6x)
		var m = c.getMatrices();
		m.pushMatrix();
		m.translate(x + PAD, y + PAD);
		m.scale(1.6f, 1.6f);
		c.drawText(tr, fpsText, 0, 0, fpsColor, true);
		m.popMatrix();

		int tx = x + PAD + 34;
		c.drawText(tr, line1, tx, y + PAD - 1, TEXT, false);
		c.drawText(tr, line2, tx, y + PAD + 8, TEXT_DIM, false);

		// 60-frame graph
		int gx = x + PAD;
		int gy = y + PAD + 18;
		c.fill(gx, gy, gx + graphW, gy + graphH, 0x40000000);
		float targetMs = 1000f / Math.max(10, cfg.targetFps);
		int targetY = gy + graphH - (int) (Math.min(1f, targetMs / 50f) * graphH);
		c.fill(gx, targetY, gx + graphW, targetY + 1, 0x557DD3FC);
		c.drawText(tr, line3, gx, gy + graphH + 3, TEXT_MUTED, false);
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
				ms(gov.hudFrameMs()), scale);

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
				+ (gov.level() > 0 ? I18n.translate("nitrogenium.hud.governor", gov.level()) : "");

		int submitted = FaceCulling.lastSubmittedQuads();
		int culled = FaceCulling.lastCulledQuads();
		int pct = submitted + culled > 0 ? Math.round(100f * culled / (submitted + culled)) : 0;
		line3 = I18n.translate("nitrogenium.hud.line3", ms(FrameProfiler.smoothed(FrameProfiler.CULL)),
				ms(FrameProfiler.smoothed(FrameProfiler.CHUNKS)), ms(FrameProfiler.smoothed(FrameProfiler.DRAW)), pct,
				dev.nitrogenium.render.region.RegionRenderer.lastDrawCalls(),
				dev.nitrogenium.render.cull.OcclusionCuller.lastEntitiesHidden(),
				dev.nitrogenium.render.cull.OcclusionCuller.lastBlockEntitiesHidden());
	}
}
