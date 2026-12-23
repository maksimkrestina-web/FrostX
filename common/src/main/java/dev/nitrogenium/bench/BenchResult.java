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
	/** Made in flight over new land; {@link #flightSeconds} is the length of one run. */
	public boolean moving;
	public double flightSeconds;
	/** Every hitch by cause: how many without the mod, ms they lost, how many with it, ms; null in older results. */
	public java.util.Map<Hitch.Cause, double[]> causes;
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
		/** Frames longer than 50 and 100 ms, and the longest. */
		public int over50, over100;
		public double longest;
		/** Average parts of a frame, Java's memory, server tick (ms) and chunks received; moving benchmark only. */
		public String parts, memory;
		public double serverTick;
		public int chunks;

		@Override
		public String toString() {
			String s = String.format(java.util.Locale.ROOT, "[%s] %.1f fps, 99%% within %.1f ms, 1%% low %.1f, >50 ms: %d, >100 ms: %d, longest %.0f ms; usual %s; slow %s",
					name, fps, p99, low, over50, over100, longest, usual, slow);
			if (memory != null) s += String.format(java.util.Locale.ROOT, "; parts: %s; memory: %s; server tick %.1f ms; chunks received %d", parts, memory, serverTick, chunks);
			return s;
		}
	}

	/** Made with the detailed benchmark, which also switches single parts of the mod. */
	public boolean detailed() {
		return steps != null && steps.size() > 4;
	}

	/** Frames longer than 50 (or 100) ms in the two runs with or without the mod. */
	public int over(int limit, boolean on) {
		if (steps == null || steps.size() < 4) return 0;
		int n = 0;
		for (int i : on ? new int[] {1, steps.size() - 2} : new int[] {0, steps.size() - 1}) n += limit == 100 ? steps.get(i).over100 : steps.get(i).over50;
		return n;
	}

	/** The longest frame of the two runs with or without the mod, ms. */
	public double longest(boolean on) {
		if (steps == null || steps.size() < 4) return 0;
		return on ? Math.max(steps.get(1).longest, steps.get(steps.size() - 2).longest) : Math.max(steps.get(0).longest, steps.get(steps.size() - 1).longest);
	}

	/** Puts the hitches in and counts them by cause; of a large number only the longest of each side are kept. */
	void take(List<Hitch> all, int keepPerSide) {
		causes = new java.util.EnumMap<>(Hitch.Cause.class);
		for (Hitch h : all) {
			double[] c = causes.computeIfAbsent(h.cause(), k -> new double[4]);
			int side = on(h) ? 2 : 0;
			c[side]++;
			c[side + 1] += h.ms;
		}
		List<Hitch> longest = new ArrayList<>(all);
		longest.sort((a, b) -> Float.compare(b.ms, a.ms));
		int[] kept = new int[2];
		longest.removeIf(h -> kept[on(h) ? 1 : 0]++ >= keepPerSide);
		longest.sort((a, b) -> a.run != b.run ? Integer.compare(a.run, b.run) : Float.compare(a.at, b.at));
		hitches = longest;
	}

	private static boolean on(Hitch h) {
		return h.run == 1 || h.run == 2;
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
		if (causes != null) {
			for (var e : causes.entrySet()) if (cause == null || e.getKey() == cause) n += (int) e.getValue()[on ? 2 : 0];
			return n;
		}
		if (hitches != null) for (Hitch h : hitches) if (on(h) == on && (cause == null || h.cause() == cause)) n++;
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
		for (int i = 2; i < list.size(); i++) if (list.get(i).hitches != null) list.get(i).hitches.forEach(Hitch::forgetDetails);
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
