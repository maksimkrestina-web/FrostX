package dev.frostx.gui;

import dev.frostx.config.FrostXConfig;
import dev.frostx.core.detect.EnvironmentDetector;
import dev.frostx.governor.FrostXRuntime;
import dev.frostx.governor.PerformanceGovernor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

/**
 * Compact translucent "pill": FPS | 1% low | frame time | 3D scale | GL backend.
 * The text is rebuilt at most four times per second, so the HUD does not allocate per frame.
 */
public final class TelemetryHud {
	private static final int PAD_X = 5;
	private static final int PAD_Y = 3;
	private static final int MARGIN = 4;

	private static long lastBuild;
	private static String text = "";
	private static int fpsColor = 0xFFFFFFFF;

	private TelemetryHud() {
	}

	public static void render(DrawContext context, RenderTickCounter tickCounter) {
		FrostXConfig cfg = FrostXConfig.get();
		if (!cfg.telemetryHud) return;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.options.hudHidden) return;

		long now = System.currentTimeMillis();
		if (now - lastBuild >= 250L || text.isEmpty()) {
			lastBuild = now;
			rebuild(cfg);
		}

		TextRenderer tr = client.textRenderer;
		int w = tr.getWidth(text) + PAD_X * 2;
		int h = tr.fontHeight + PAD_Y * 2;
		int sw = context.getScaledWindowWidth();
		int sh = context.getScaledWindowHeight();
		int x = switch (cfg.hudPosition) {
			case TOP_LEFT, BOTTOM_LEFT -> MARGIN;
			case TOP_RIGHT, BOTTOM_RIGHT -> sw - w - MARGIN;
		};
		int y = switch (cfg.hudPosition) {
			case TOP_LEFT, TOP_RIGHT -> MARGIN;
			case BOTTOM_LEFT, BOTTOM_RIGHT -> sh - h - MARGIN - 22; // stay above the hotbar
		};

		int bg = 0x99101820;
		// rounded pill: body plus 1px-inset caps
		context.fill(x + 1, y, x + w - 1, y + h, bg);
		context.fill(x, y + 1, x + 1, y + h - 1, bg);
		context.fill(x + w - 1, y + 1, x + w, y + h - 1, bg);
		context.fill(x + 1, y + h - 1, x + w - 1, y + h, fpsColor & 0x80FFFFFF);
		context.drawTextWithShadow(tr, text, x + PAD_X, y + PAD_Y + 1, 0xFFFFFFFF);
	}

	private static void rebuild(FrostXConfig cfg) {
		PerformanceGovernor gov = PerformanceGovernor.get();
		float fps = gov.hudFps();
		float low = gov.hudOnePercentLowFps();
		float ms = gov.hudFrameMs();
		int scale = (int) Math.round(FrostXRuntime.activeRenderScale() * 100.0);
		String backend = EnvironmentDetector.get().backend().displayName();

		StringBuilder sb = new StringBuilder(64);
		sb.append("FPS ").append(Math.round(fps))
				.append("  1% ").append(Math.round(low))
				.append("  ").append(Math.round(ms * 10f) / 10f).append(" ms")
				.append("  3D ").append(scale).append('%')
				.append("  ").append(backend);
		if (gov.level() > 0) sb.append("  G").append(gov.level());
		text = sb.toString();

		float ratio = fps / Math.max(1, cfg.targetFps);
		fpsColor = ratio >= 0.95f ? 0xFF55FF7F : ratio >= 0.7f ? 0xFFFFD35A : 0xFFFF5F5F;
	}
}
