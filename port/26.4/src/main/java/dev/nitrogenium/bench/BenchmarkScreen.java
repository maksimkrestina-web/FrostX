package dev.nitrogenium.bench;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
		int w = Math.min(400, width - 16), x = (width - w) / 2, bw = (w - 12) / 4, y = height - 26;
		Minecraft mc = Minecraft.getInstance();
		CryoButton start = addRenderableWidget(new CryoButton(x, y, bw, 20,
				Component.translatable(shown() == null ? "nitrogenium.bench.start" : "nitrogenium.bench.again"), b -> Benchmark.start(mc)).primary());
		start.active = mc.level != null;
		CryoButton detailed = addRenderableWidget(new CryoButton(x + bw + 4, y, bw, 20, Component.translatable("nitrogenium.bench.detailed"), b -> Benchmark.startDetailed(mc)));
		detailed.active = mc.level != null;
		copy = addRenderableWidget(new CryoButton(x + 2 * (bw + 4), y, bw, 20, Component.translatable("nitrogenium.bench.copy"), b -> {
			mc.keyboardHandler.setClipboard(text(shown()));
			copiedAt = System.currentTimeMillis();
			b.setMessage(Component.translatable("nitrogenium.chat.copied"));
		}));
		copy.active = shown() != null;
		addRenderableWidget(new CryoButton(x + 3 * (bw + 4), y, w - 3 * (bw + 4), 20, Component.translatable("gui.done"), b -> onClose()));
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

	/** Label, without, with, whether more is better, and the spread between equal runs in percent. */
	private record Line(String key, double off, double on, boolean higherIsBetter, double noise) {
	}

	private static List<Line> lines(BenchResult r) {
		List<Line> l = new java.util.ArrayList<>();
		l.add(new Line("nitrogenium.bench.fps", r.fpsOff, r.fpsOn, true, r.noise()));
		l.add(new Line("nitrogenium.bench.low", r.lowOff, r.lowOn, true, r.lowNoise()));
		if (r.p99Off > 0) l.add(new Line("nitrogenium.bench.p99", r.p99Off, r.p99On, false, r.p99Noise()));
		l.add(new Line("nitrogenium.bench.median", r.medianOff, r.medianOn, false, 0));
		l.add(new Line("nitrogenium.bench.work", r.workOff, r.workOn, false, 0));
		return l;
	}

	private BenchResult judged;
	private Component egg;

	/** How many hitches there were with and without the mod, and what caused them; null in old results. */
	private static Component hitches(BenchResult r) {
		if (r.hitches == null) return null;
		if (r.hitches.isEmpty()) return Component.translatable("nitrogenium.bench.no_hitches");
		StringBuilder s = new StringBuilder();
		for (Hitch.Cause cause : Hitch.Cause.values()) {
			int n = r.hitches(false, cause) + r.hitches(true, cause);
			if (n > 0) s.append(s.isEmpty() ? "" : ", ").append(I18n.get("nitrogenium.bench.cause." + cause.name().toLowerCase(Locale.ROOT))).append(' ').append(n);
		}
		return Component.translatable("nitrogenium.bench.hitches", r.hitches(false, null), r.hitches(true, null), s.toString());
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
	protected void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta) {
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
		List<Line> lines = lines(r);
		panel(c, x, y, w, 20 + lines.size() * ROW);
		Ui.text(c, font, Component.translatable("nitrogenium.bench.optimizations"), x + 8, y + 5, CryoTheme.TEXT_DIM, false);
		right(c, I18n.get("nitrogenium.bench.off"), c1, y + 5, CryoTheme.TEXT_DIM);
		right(c, I18n.get("nitrogenium.bench.on"), c2, y + 5, CryoTheme.ICE);
		int ly = y + 18;
		for (Line l : lines) {
			double change = BenchStats.change(l.off(), l.on());
			boolean good = l.higherIsBetter() == change > 0;
			int col = Math.abs(change) < Math.max(2, l.noise()) ? CryoTheme.TEXT_DIM : good ? CryoTheme.EMERALD : CryoTheme.ROSE;
			Ui.text(c, font, CryoTheme.fit(font, I18n.get(l.key()), c1 - x - 44), x + 8, ly, CryoTheme.TEXT, false);
			right(c, n(l.off()), c1, ly, CryoTheme.TEXT_DIM);
			right(c, n(l.on()), c2, ly, CryoTheme.TEXT);
			right(c, percent(change), c3, ly, col);
			ly += ROW;
		}
		y += 26 + lines.size() * ROW;
		int vcol = switch (r.verdict()) {
			case FASTER -> CryoTheme.EMERALD;
			case SLOWER -> CryoTheme.ROSE;
			default -> CryoTheme.AMBER;
		};
		for (var line : font.split(verdict(r), w - 8)) {
			Ui.text(c, font, line, x + 4, y, vcol, false);
			y += 10;
		}
		if (r.partlyCapped()) {
			for (var line : font.split(Component.translatable("nitrogenium.bench.partly_capped"), w - 8)) {
				Ui.text(c, font, line, x + 4, y, CryoTheme.AMBER, false);
				y += 10;
			}
		}
		Component hitches = hitches(r);
		if (hitches != null) {
			for (var line : font.split(hitches, w - 8)) {
				Ui.text(c, font, line, x + 4, y, CryoTheme.TEXT, false);
				y += 10;
			}
		}
		if (r.detailed()) {
			for (var line : font.split(Component.translatable("nitrogenium.bench.detailed_done"), w - 8)) {
				Ui.text(c, font, line, x + 4, y, CryoTheme.ICE, false);
				y += 10;
			}
		}
		if (r != judged) {
			judged = r;
			egg = dev.nitrogenium.egg.Eggs.bench(r.fpsOn);
		}
		if (egg != null) {
			Ui.text(c, font, CryoTheme.fit(font, egg.getString(), w - 8), x + 4, y, CryoTheme.AMBER, false);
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

	private void right(GuiGraphicsExtractor c, String s, int x, int y, int color) {
		Ui.text(c, font, s, x - font.width(s), y, color, false);
	}

	/** Plain text for a message or a bug report. */
	public static String text(BenchResult r) {
		StringBuilder s = new StringBuilder("Nitrogenium ").append(r.mod).append(", ").append(place(r)).append('\n')
				.append(r.renderer).append(", ").append(r.date).append('\n');
		for (Line l : lines(r)) {
			s.append(I18n.get(l.key())).append(": ").append(n(l.off())).append(" -> ").append(n(l.on()))
					.append(" (").append(percent(BenchStats.change(l.off(), l.on()))).append(")\n");
		}
		s.append(verdict(r).getString()).append('\n');
		if (r.partlyCapped()) s.append(I18n.get("nitrogenium.bench.partly_capped")).append('\n');
		s.append("runs: ").append(n(r.runs[0])).append(" / ").append(n(r.runs[1])).append(" / ").append(n(r.runs[2])).append(" / ").append(n(r.runs[3]));
		if (r.tempBefore > 0) s.append(", CPU ").append(r.tempBefore).append(" -> ").append(r.tempAfter).append(" \u00b0C");
		if (r.lows != null) s.append("\n1% low: ").append(n(r.lows[0])).append(" / ").append(n(r.lows[1])).append(" / ").append(n(r.lows[2])).append(" / ").append(n(r.lows[3]));
		if (r.hitches != null) {
			s.append("\n").append(hitches(r).getString());
			for (int i = 0; i < r.hitches.size() && i < 12; i++) s.append("\n").append(r.hitches.get(i));
			if (r.steps != null) for (BenchResult.Run run : r.steps) s.append("\n").append(run);
			s.append("\nJava: ").append(dev.nitrogenium.core.jvm.JvmTuner.status()).append(", ").append(Runtime.getRuntime().maxMemory() >> 20).append(" MB");
		}
		if (r.faults != null && !r.faults.isEmpty()) s.append("\nfaults: ").append(r.faults);
		return s.toString();
	}
}
