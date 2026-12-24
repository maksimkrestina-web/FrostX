package dev.nitrogenium.bench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.nitrogenium.Nitrogenium;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/** One finished benchmark: averages, the single runs behind them and where it was measured. */
public final class BenchResult {
	public String date, minecraft, mod, device, renderer, screen;
	public boolean sodium;
	public int renderDistance;
	public double fpsOff, fpsOn, lowOff, lowOn, medianOff, medianOn, p99Off, p99On, workOff, workOn;
	/** Average FPS of the four runs in the order they were made: off, on, on, off. */
	public double[] runs = new double[4];
	/** 1 % low of the four runs; null in results of older versions. */
	public double[] lows;
	/** Time 99 % of the frames stay under, for the four runs; null in results of older versions. */
	public double[] p99s;
	/** Frames that took far longer than the others; null in results of older versions. */
	public List<Hitch> hitches;
	/** Every run in the order it was made, with what its frames were made of; null in results of older versions. */
	public List<Run> steps;
	/** Hottest CPU temperature seen before and after, or -1. */
	public int tempBefore = -1, tempAfter = -1;
	/** Parts of the mod that had switched themselves off. */
	public String faults = "";

	private static final int KEEP = 20;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static List<BenchResult> history;

	public static final class Run {
		public String name;
		public double fps, p99, low;
		public String usual, slow;

		@Override
		public String toString() {
			return String.format(java.util.Locale.ROOT, "[%s] %.1f fps, 99%% within %.1f ms, 1%% low %.1f; usual %s; slow %s", name, fps, p99, low, usual, slow);
		}
	}

	/** Made with the detailed benchmark, which also switches single parts of the mod. */
	public boolean detailed() {
		return steps != null && steps.size() > 4;
	}

	public double change() {
		return BenchStats.change(fpsOff, fpsOn);
	}

	public double noise() {
		return BenchStats.noise(runs[0], runs[3], runs[1], runs[2]);
	}

	/** Spread of the 1 % low between equal runs, in percent (0 = unknown). */
	public double lowNoise() {
		return lows != null && lows.length == 4 ? BenchStats.noise(lows[0], lows[3], lows[1], lows[2]) : 0;
	}

	/** Spread of the 99 % frame time between equal runs, in percent (0 = unknown). */
	public double p99Noise() {
		return p99s != null && p99s.length == 4 ? BenchStats.noise(p99s[0], p99s[3], p99s[1], p99s[2]) : 0;
	}

	/** A run with the mod sat on the refresh rate of the screen: the real gain may be larger than measured. */
	public boolean partlyCapped() {
		return verdict() != BenchStats.Verdict.CAPPED && (BenchStats.capped(runs[1]) || BenchStats.capped(runs[2]));
	}

	/** Hitches in the runs with or without the optimizations, of one cause or (null) of any. */
	public int hitches(boolean on, Hitch.Cause cause) {
		int n = 0;
		if (hitches != null) for (Hitch h : hitches) if ((h.run == 1 || h.run == 2) == on && (cause == null || h.cause() == cause)) n++;
		return n;
	}

	public BenchStats.Verdict verdict() {
		return BenchStats.verdict(runs[0], runs[3], runs[1], runs[2]);
	}

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("nitrogenium").resolve("benchmarks.json");
	}

	/** Earlier results, newest first. */
	public static List<BenchResult> history() {
		if (history != null) return history;
		history = new ArrayList<>();
		Path f = file();
		if (!Files.isRegularFile(f)) return history;
		try {
			List<BenchResult> read = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), new TypeToken<List<BenchResult>>() {
			}.getType());
			if (read != null) for (BenchResult r : read) if (r != null && r.runs != null && r.runs.length == 4) history.add(r);
		} catch (Exception e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not read {}: {}", f, e.toString());
		}
		return history;
	}

	static void add(BenchResult r) {
		List<BenchResult> list = history();
		list.add(0, r);
		while (list.size() > KEEP) list.remove(list.size() - 1);
		String json = GSON.toJson(list);
		dev.nitrogenium.util.IoExecutor.submit(() -> {
			Path f = file();
			try {
				Files.createDirectories(f.getParent());
				Files.writeString(f, json, StandardCharsets.UTF_8);
			} catch (java.io.IOException e) {
				Nitrogenium.LOGGER.warn("[Nitrogenium] Could not save {}: {}", f, e.toString());
			}
		});
	}
}
