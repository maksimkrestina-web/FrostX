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
	/** The page that explains the flight before it starts. */
	private boolean flight;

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
		int w = Math.min(400, width - 16), x = (width - w) / 2, y = height - 26;
		Minecraft mc = Minecraft.getInstance();
		if (flight) {
			CryoButton go = addRenderableWidget(new CryoButton(x, y, (w - 4) / 2, 20, Component.translatable("nitrogenium.bench.flight.go"), b -> Benchmark.startMoving(mc)).primary());
			go.active = mc.level != null && Flight.refusal(mc) == null;
			addRenderableWidget(new CryoButton(x + (w - 4) / 2 + 4, y, w - (w - 4) / 2 - 4, 20, Component.translatable("gui.back"), b -> flight(false)));
			return;
		}
		// five buttons in a row, or three and two where they would be too narrow for their text
		boolean rows = twoRows();
		int bw = rows ? (w - 8) / 3 : (w - 16) / 5, y1 = rows ? y - 24 : y, half = (w - 4) / 2;
		CryoButton start = addRenderableWidget(new CryoButton(x, y1, bw, 20,
				Component.translatable(shown() == null ? "nitrogenium.bench.start" : "nitrogenium.bench.again"), b -> Benchmark.start(mc)).primary());
		start.active = mc.level != null;
		CryoButton detailed = addRenderableWidget(new CryoButton(x + bw + 4, y1, bw, 20, Component.translatable("nitrogenium.bench.detailed"), b -> Benchmark.startDetailed(mc)));
		detailed.active = mc.level != null;
		CryoButton moving = addRenderableWidget(new CryoButton(x + 2 * (bw + 4), y1, rows ? w - 2 * (bw + 4) : bw, 20, Component.translatable("nitrogenium.bench.flight"), b -> flight(true)));
		moving.active = mc.level != null;
		copy = addRenderableWidget(new CryoButton(rows ? x : x + 3 * (bw + 4), y, rows ? half : bw, 20, Component.translatable("nitrogenium.bench.copy"), b -> {
			mc.keyboardHandler.setClipboard(text(shown()));
			copiedAt = System.currentTimeMillis();
			b.setMessage(Component.translatable("nitrogenium.chat.copied"));
		}));
		copy.active = shown() != null;
		addRenderableWidget(new CryoButton(rows ? x + half + 4 : x + 4 * (bw + 4), y, rows ? w - half - 4 : w - 4 * (bw + 4), 20, Component.translatable("gui.done"), b -> onClose()));
	}

	private boolean twoRows() {
		return width - 16 < 380;
	}

	private void flight(boolean on) {
		flight = on;
		rebuildWidgets();
	}

	/** A paused game sends no chunks, and the way back from a flight needs them. */
	@Override
	public boolean isPauseScreen() {
		return super.isPauseScreen() && !Flight.open();
	}

	@Override
	public void tick() {
		super.tick();
		if (copy != null && copiedAt != 0 && System.currentTimeMillis() - copiedAt > 1500) {
			copiedAt = 0;
			copy.setMessage(Component.translatable("nitrogenium.bench.copy"));
		}
	}

	private static String n(double v) {
		return String.format(Locale.ROOT, v < 100 ? "%.1f" : "%.0f", v);
	}

	/** Numbers of frames are whole, and a percentage of a handful of them says nothing. */
	private static boolean counted(Line l) {
		return l.key().startsWith("nitrogenium.bench.over");
	}

	private static String n(Line l, double v) {
		return counted(l) ? String.valueOf(Math.round(v)) : n(v);
	}

	private static String percent(Line l) {
		return counted(l) ? "" : percent(BenchStats.change(l.off(), l.on()));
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
		if (r.moving) {
			l.add(new Line("nitrogenium.bench.over50", r.over(50, false), r.over(50, true), false, 0));
			l.add(new Line("nitrogenium.bench.over100", r.over(100, false), r.over(100, true), false, 0));
			l.add(new Line("nitrogenium.bench.longest", r.longest(false), r.longest(true), false, 0));
			return l;
		}
		l.add(new Line("nitrogenium.bench.median", r.medianOff, r.medianOn, false, 0));
		l.add(new Line("nitrogenium.bench.work", r.workOff, r.workOn, false, 0));
		return l;
	}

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
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		int w = Math.min(400, width - 16), x = (width - w) / 2, y = HEADER + 6;
		BenchResult r = flight ? null : shown();
		if (r == null) {
			int h = 8;
			var text = font.split(Component.translatable(flight ? "nitrogenium.bench.flight.about" : "nitrogenium.bench.about"), w - 16);
			panel(c, x, y, w, text.size() * 10 + 2 * h);
			for (int i = 0; i < text.size(); i++) Ui.text(c, font, text.get(i), x + 8, y + h + i * 10, CryoTheme.TEXT, false);
			y += text.size() * 10 + 2 * h + 6;
			if (Minecraft.getInstance().level == null) {
				Ui.text(c, font, Component.translatable("nitrogenium.bench.need_world"), x + 8, y, CryoTheme.AMBER, false);
			} else if (flight) {
				String no = Flight.refusal(Minecraft.getInstance());
				if (no != null) Ui.text(c, font, CryoTheme.fit(font, I18n.get(no), w - 16), x + 8, y, CryoTheme.AMBER, false);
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
			right(c, n(l, l.off()), c1, ly, CryoTheme.TEXT_DIM);
			right(c, n(l, l.on()), c2, ly, CryoTheme.TEXT);
			right(c, percent(l), c3, ly, col);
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
		y += 3;
		Ui.text(c, font, CryoTheme.fit(font, place(r), w - 8), x + 4, y, CryoTheme.TEXT_DIM, false);
		y += 14;
		List<BenchResult> old = BenchResult.history();
		int bottom = height - (twoRows() ? 56 : 32);
		if (old.size() > 1 && y + 24 < bottom) {
			Ui.text(c, font, Component.translatable("nitrogenium.bench.history"), x + 4, y, CryoTheme.ICE, false);
			y += 12;
			for (int i = 1; i < old.size() && y + 10 < bottom; i++, y += 11) {
				BenchResult o = old.get(i);
				String s = o.date + "  " + (o.moving ? I18n.get("nitrogenium.bench.flight") + "  " : "") + n(o.fpsOff) + " \u2192 " + n(o.fpsOn) + " FPS (" + percent(o.change()) + ")  " + place(o);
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

	/** The text as a file next to the settings: a phone's clipboard may cut it. */
	static void writeReport(BenchResult r) {
		String text = text(r);
		dev.nitrogenium.util.IoExecutor.submit(() -> {
			var f = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("nitrogenium").resolve("flight-report.txt");
			try {
				java.nio.file.Files.createDirectories(f.getParent());
				java.nio.file.Files.writeString(f, text, java.nio.charset.StandardCharsets.UTF_8);
			} catch (java.io.IOException e) {
				dev.nitrogenium.Nitrogenium.LOGGER.warn("[Nitrogenium] Could not save {}: {}", f, e.toString());
			}
		});
	}

	/** Plain text for a message or a bug report. */
	public static String text(BenchResult r) {
		StringBuilder s = new StringBuilder("Nitrogenium ").append(r.mod).append(", ").append(place(r)).append('\n')
				.append(r.renderer).append(", ").append(r.date).append('\n');
		if (r.moving) s.append(I18n.get("nitrogenium.bench.flight")).append(String.format(Locale.ROOT, ", 4 x %.0f s\n", r.flightSeconds));
		for (Line l : lines(r)) {
			s.append(I18n.get(l.key())).append(": ").append(n(l, l.off())).append(" -> ").append(n(l, l.on()));
			if (!counted(l)) s.append(" (").append(percent(l)).append(")");
			s.append('\n');
		}
		s.append(verdict(r).getString()).append('\n');
		if (r.partlyCapped()) s.append(I18n.get("nitrogenium.bench.partly_capped")).append('\n');
		s.append("runs: ").append(n(r.runs[0])).append(" / ").append(n(r.runs[1])).append(" / ").append(n(r.runs[2])).append(" / ").append(n(r.runs[3]));
		if (r.tempBefore > 0) s.append(", CPU ").append(r.tempBefore).append(" -> ").append(r.tempAfter).append(" \u00b0C");
		if (r.lows != null) s.append("\n1% low: ").append(n(r.lows[0])).append(" / ").append(n(r.lows[1])).append(" / ").append(n(r.lows[2])).append(" / ").append(n(r.lows[3]));
		if (r.hitches != null) {
			s.append("\n").append(hitches(r).getString());
			if (r.causes != null) for (var e : r.causes.entrySet()) {
				double[] v = e.getValue();
				s.append(String.format(Locale.ROOT, "\n%s: off %.0f (%.0f ms), on %.0f (%.0f ms)", e.getKey().name().toLowerCase(Locale.ROOT), v[0], v[1], v[2], v[3]));
			}
			for (int i = 0; i < r.hitches.size() && (r.moving || i < 12); i++) s.append("\n").append(r.hitches.get(i));
			if (r.steps != null) for (BenchResult.Run run : r.steps) s.append("\n").append(run);
			s.append("\nJava: ").append(dev.nitrogenium.core.jvm.JvmTuner.status()).append(", ").append(Runtime.getRuntime().maxMemory() >> 20).append(" MB");
		}
		if (r.faults != null && !r.faults.isEmpty()) s.append("\nfaults: ").append(r.faults);
		return s.toString();
	}
}
