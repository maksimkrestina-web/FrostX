package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Best-effort Android/Linux thermal reader. Many Android 10+ devices hide thermal zones from apps;
 * then {@link #isHot()} is always false and the governor relies on frame times alone.
 * <p>
 * Reads happen on a low-priority daemon thread every few seconds, never on the render thread.
 */
public final class ThermalProbe {
	private static final Path ROOT = Path.of("/sys/class/thermal");
	private static final float CPU_HOT_C = 80f;
	private static final float SKIN_HOT_C = 43f;

	private static volatile float cpuC = Float.NaN;
	private static volatile float skinC = Float.NaN;
	private static volatile boolean started;

	private ThermalProbe() {
	}

	public static synchronized void start() {
		if (started) return;
		started = true;
		List<Zone> zones = discover();
		if (zones.isEmpty()) {
			Nitrogenium.LOGGER.info("[Nitrogenium] No readable thermal zones; governor uses frame times only");
			return;
		}
		Thread t = new Thread(() -> loop(zones), "Nitrogenium-Thermal");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	public static boolean isHot() {
		float c = cpuC;
		float s = skinC;
		return (!Float.isNaN(c) && c >= CPU_HOT_C) || (!Float.isNaN(s) && s >= SKIN_HOT_C);
	}

	/** Highest CPU/SoC temperature in °C, or NaN when unavailable. */
	public static float cpuTemperature() {
		return cpuC;
	}

	private record Zone(Path temp, boolean skin) {
	}

	private static List<Zone> discover() {
		List<Zone> zones = new ArrayList<>();
		if (!Files.isDirectory(ROOT)) return zones;
		try (DirectoryStream<Path> dirs = Files.newDirectoryStream(ROOT, "thermal_zone*")) {
			for (Path dir : dirs) {
				String type = readLine(dir.resolve("type"));
				if (type == null || readCelsius(dir.resolve("temp")) == null) continue;
				String t = type.toLowerCase(Locale.ROOT);
				boolean skin = t.contains("skin") || t.contains("battery") || t.contains("quiet");
				boolean cpu = t.contains("cpu") || t.contains("soc") || t.contains("tsens") || t.contains("cluster")
						|| t.contains("big") || t.contains("gpu");
				if (skin || cpu) zones.add(new Zone(dir.resolve("temp"), skin));
			}
		} catch (IOException | RuntimeException ignored) {
			// unreadable
		}
		return zones;
	}

	private static void loop(List<Zone> zones) {
		while (true) {
			float maxCpu = Float.NaN;
			float maxSkin = Float.NaN;
			for (Zone z : zones) {
				Float c = readCelsius(z.temp());
				if (c == null) continue;
				if (z.skin()) maxSkin = Float.isNaN(maxSkin) ? c : Math.max(maxSkin, c);
				else maxCpu = Float.isNaN(maxCpu) ? c : Math.max(maxCpu, c);
			}
			cpuC = maxCpu;
			skinC = maxSkin;
			try {
				Thread.sleep(3000L);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private static Float readCelsius(Path p) {
		String s = readLine(p);
		if (s == null) return null;
		try {
			float v = Float.parseFloat(s.trim());
			if (v > 1000f) v /= 1000f; // millidegrees
			return (v > -40f && v < 150f) ? v : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String readLine(Path p) {
		try (BufferedReader r = Files.newBufferedReader(p, StandardCharsets.US_ASCII)) {
			return r.readLine();
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}
}
