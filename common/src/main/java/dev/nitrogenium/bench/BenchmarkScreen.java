package dev.nitrogenium.bench;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/** Starts the benchmark and shows its result: a table, a plain verdict and the earlier results. */
public final class BenchmarkScreen extends CryoScreen {
	private static final int ROW = 13;
	private CryoButton copy;
	private long copiedAt;

	public BenchmarkScreen(Screen parent) {
		super(Component.translatable("nitrogenium.bench.title"), parent);
	}

	private static BenchResult shown() {
		if (Benchmark.last() != null) return Benchmark.last();
		List<BenchResult> h = BenchResult.history();
		return h.isEmpty() ? null : h.get(0);
	}

	@Override
	protected void init() {
		int w = Math.min(400, width - 16), x = (width - w) / 2, bw = (w - 8) / 3, y = height - 26;
		Minecraft mc = Minecraft.getInstance();
		CryoButton start = addRenderableWidget(new CryoButton(x, y, bw, 20,
				Component.translatable(shown() == null ? "nitrogenium.bench.start" : "nitrogenium.bench.again"), b -> Benchmark.start(mc)).primary());
		start.active = mc.level != null;
		copy = addRenderableWidget(new CryoButton(x + bw + 4, y, bw, 20, Component.translatable("nitrogenium.bench.copy"), b -> {
			mc.keyboardHandler.setClipboard(text(shown()));
			copiedAt = System.currentTimeMillis();
			b.setMessage(Component.translatable("nitrogenium.chat.copied"));
		}));
		copy.active = shown() != null;
		addRenderableWidget(new CryoButton(x + 2 * (bw + 4), y, w - 2 * (bw + 4), 20, Component.translatable("gui.done"), b -> onClose()));
	}

	@Override
	public void tick() {
		super.tick();
		if (copiedAt != 0 && System.currentTimeMillis() - copiedAt > 1500) {
			copiedAt = 0;
			copy.setMessage(Component.translatable("nitrogenium.bench.copy"));
		}
	}

	private static String n(double v) {
		return String.format(Locale.ROOT, v < 100 ? "%.1f" : "%.0f", v);
	}

	private static String percent(double v) {
		return Math.abs(v) < 0.5 ? "0%" : String.format(Locale.ROOT, "%+.0f%%", v);
	}

	/** Label, without, with, change in percent, and whether more is better. */
	private record Line(String key, double off, double on, boolean higherIsBetter) {
	}

	private static List<Line> lines(BenchResult r) {
		return List.of(new Line("nitrogenium.bench.fps", r.fpsOff, r.fpsOn, true),
				new Line("nitrogenium.bench.low", r.lowOff, r.lowOn, true),
				new Line("nitrogenium.bench.median", r.medianOff, r.medianOn, false),
				new Line("nitrogenium.bench.work", r.workOff, r.workOn, false));
	}

	private static Component verdict(BenchResult r) {
		return switch (r.verdict()) {
			case FASTER -> Component.translatable("nitrogenium.bench.faster", Math.round(r.change()), Math.round(r.noise()));
			case SLOWER -> Component.translatable("nitrogenium.bench.slower", Math.round(-r.change()), Math.round(r.noise()));
			case SAME -> Component.translatable("nitrogenium.bench.same", Math.round(Math.max(2, r.noise())));
			case CAPPED -> Component.translatable("nitrogenium.bench.capped", Math.round(r.fpsOn));
		};
	}

	@Override
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		int w = Math.min(400, width - 16), x = (width - w) / 2, y = HEADER + 6;
		BenchResult r = shown();
		if (r == null) {
			int h = 8;
			var text = font.split(Component.translatable("nitrogenium.bench.about"), w - 16);
			panel(c, x, y, w, text.size() * 10 + 2 * h);
			for (int i = 0; i < text.size(); i++) Ui.text(c, font, text.get(i), x + 8, y + h + i * 10, CryoTheme.TEXT, false);
			y += text.size() * 10 + 2 * h + 6;
			if (Minecraft.getInstance().level == null) {
				Ui.text(c, font, Component.translatable("nitrogenium.bench.need_world"), x + 8, y, CryoTheme.AMBER, false);
			}
			return;
		}
		int c1 = x + w * 56 / 100, c2 = x + w * 80 / 100, c3 = x + w - 8;
		panel(c, x, y, w, 20 + 4 * ROW);
		Ui.text(c, font, Component.translatable("nitrogenium.bench.optimizations"), x + 8, y + 5, CryoTheme.TEXT_DIM, false);
		right(c, I18n.get("nitrogenium.bench.off"), c1, y + 5, CryoTheme.TEXT_DIM);
		right(c, I18n.get("nitrogenium.bench.on"), c2, y + 5, CryoTheme.ICE);
		int ly = y + 18;
		for (Line l : lines(r)) {
			double change = BenchStats.change(l.off(), l.on());
			boolean good = l.higherIsBetter() == change > 0;
			int col = Math.abs(change) < 2 ? CryoTheme.TEXT_DIM : good ? CryoTheme.EMERALD : CryoTheme.ROSE;
			Ui.text(c, font, CryoTheme.fit(font, I18n.get(l.key()), c1 - x - 44), x + 8, ly, CryoTheme.TEXT, false);
			right(c, n(l.off()), c1, ly, CryoTheme.TEXT_DIM);
			right(c, n(l.on()), c2, ly, CryoTheme.TEXT);
			right(c, percent(change), c3, ly, col);
			ly += ROW;
		}
		y += 26 + 4 * ROW;
		int vcol = switch (r.verdict()) {
			case FASTER -> CryoTheme.EMERALD;
			case SLOWER -> CryoTheme.ROSE;
			default -> CryoTheme.AMBER;
		};
		for (var line : font.split(verdict(r), w - 8)) {
			Ui.text(c, font, line, x + 4, y, vcol, false);
			y += 10;
		}
		y += 3;
		Ui.text(c, font, CryoTheme.fit(font, place(r), w - 8), x + 4, y, CryoTheme.TEXT_DIM, false);
		y += 14;
		List<BenchResult> old = BenchResult.history();
		int bottom = height - 32;
		if (old.size() > 1 && y + 24 < bottom) {
			Ui.text(c, font, Component.translatable("nitrogenium.bench.history"), x + 4, y, CryoTheme.ICE, false);
			y += 12;
			for (int i = 1; i < old.size() && y + 10 < bottom; i++, y += 11) {
				BenchResult o = old.get(i);
				String s = o.date + "  " + n(o.fpsOff) + " \u2192 " + n(o.fpsOn) + " FPS (" + percent(o.change()) + ")  " + place(o);
				Ui.text(c, font, CryoTheme.fit(font, s, w - 8), x + 4, y, CryoTheme.TEXT_DIM, false);
			}
		}
	}

	private static String place(BenchResult r) {
		return "MC " + r.minecraft + (r.sodium ? " + Sodium" : "") + ", " + I18n.get("nitrogenium.bench.chunks", r.renderDistance) + ", " + r.screen + ", " + r.device;
	}

	private void right(GuiGraphics c, String s, int x, int y, int color) {
		Ui.text(c, font, s, x - font.width(s), y, color, false);
	}

	/** Plain text for a message or a bug report. */
	static String text(BenchResult r) {
		StringBuilder s = new StringBuilder("Nitrogenium ").append(r.mod).append(", ").append(place(r)).append('\n')
				.append(r.renderer).append(", ").append(r.date).append('\n');
		for (Line l : lines(r)) {
			s.append(I18n.get(l.key())).append(": ").append(n(l.off())).append(" -> ").append(n(l.on()))
					.append(" (").append(percent(BenchStats.change(l.off(), l.on()))).append(")\n");
		}
		s.append(verdict(r).getString()).append('\n');
		s.append("runs: ").append(n(r.runs[0])).append(" / ").append(n(r.runs[1])).append(" / ").append(n(r.runs[2])).append(" / ").append(n(r.runs[3]));
		if (r.tempBefore > 0) s.append(", CPU ").append(r.tempBefore).append(" -> ").append(r.tempAfter).append(" \u00b0C");
		if (r.faults != null && !r.faults.isEmpty()) s.append("\nfaults: ").append(r.faults);
		return s.toString();
	}
}
