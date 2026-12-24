package dev.nitrogenium.governor;

import dev.nitrogenium.Nitrogenium;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Temperature monitor for phones and PCs, read on a low-priority daemon thread every two seconds.
 * <ul>
 * <li>Android and Linux: {@code /sys/class/thermal} zones (CPU, GPU, skin, battery) and the
 * battery's own sensor. Many Android 10+ phones hide some or all of these from apps.</li>
 * <li>Linux PCs: {@code /sys/class/hwmon} (k10temp, coretemp, zenpower for the CPU; amdgpu,
 * nouveau, radeon for the GPU).</li>
 * <li>NVIDIA graphics cards on Windows and Linux: {@code nvidia-smi}, which ships with the driver.</li>
 * </ul>
 * Windows and macOS do not expose CPU temperature to a normal (non-admin) process, so it stays
 * unavailable there. Every value is NaN when unknown.
 * <p>
 * Nothing here runs on the render thread: the getters only read volatile fields. The worker never
 * waits on a process without a timeout, drops sensors that are slow to read (some Android zones
 * sit behind a sleeping I2C bus), and if it stops producing readings (a read hangs in the kernel)
 * the values go back to NaN after {@link #STALE_MS}, so a stale "hot" never holds the governor.
 * On systems without readable sensors the thread logs one line and ends.
 */
public final class ThermalProbe {
	private static final boolean ANDROID = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT).contains("android")
			|| System.getenv("POJAV_RENDERER") != null || System.getenv("ANDROID_ROOT") != null
			|| System.getProperty("pojav.path.minecraft") != null;

	private static volatile float cpuC = Float.NaN;
	private static volatile float gpuC = Float.NaN;
	private static volatile float deviceC = Float.NaN;
	private static volatile boolean deviceIsBattery;
	/** Battery charge in percent, -1 when unknown. Read here so the game thread never touches sysfs. */
	private static volatile int batteryPercent = -1;
	private static final Path[] BATTERY_CAPACITY = {Path.of("/sys/class/power_supply/battery/capacity"),
			Path.of("/sys/class/power_supply/BAT0/capacity"), Path.of("/sys/class/power_supply/BAT1/capacity")};
	private static final long BATTERY_POLL_MS = 30_000L;
	private static volatile boolean started;
	/** Time of the last completed poll; values older than {@link #STALE_MS} read as unknown. */
	private static volatile long updatedMs;

	private static final long POLL_MS = 2000L;
	private static final long STALE_MS = 10_000L;
	/** A sensor whose read takes longer than this twice in a row is dropped. */
	private static final long SLOW_READ_NANOS = 250_000_000L;
	private static final long NVIDIA_TIMEOUT_MS = 2000L;
	/** Degrees below the hot limit from which the governor stops raising quality. */
	private static final float WARM_MARGIN = 5f;

	private enum Kind { CPU, GPU, SKIN, BATTERY }

	private static final class Source {
		final Path file;
		final Kind kind;
		final float divisor;
		int slowReads;

		Source(Path file, Kind kind, float divisor) {
			this.file = file;
			this.kind = kind;
			this.divisor = divisor;
		}

		Path file() {
			return file;
		}

		Kind kind() {
			return kind;
		}

		float divisor() {
			return divisor;
		}
	}

	private ThermalProbe() {
	}

	public static synchronized void start() {
		if (started) return;
		started = true;
		Thread t = new Thread(ThermalProbe::run, "Nitrogenium-Thermal");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		t.start();
	}

	/** Highest CPU / SoC temperature in °C, or NaN. */
	public static float cpuTemperature() {
		return fresh() ? cpuC : Float.NaN;
	}

	private static boolean fresh() {
		return System.currentTimeMillis() - updatedMs <= STALE_MS;
	}

	/** GPU temperature in °C, or NaN. */
	public static float gpuTemperature() {
		return fresh() ? gpuC : Float.NaN;
	}

	/** Battery (or, if no battery sensor, phone body) temperature in °C, or NaN. */
	public static float deviceTemperature() {
		return fresh() ? deviceC : Float.NaN;
	}

	public static boolean deviceIsBattery() {
		return deviceIsBattery;
	}

	/** Battery charge in percent, or -1 where the system does not expose it (or it is stale). */
	public static int batteryPercent() {
		return System.currentTimeMillis() - updatedMs <= STALE_MS + BATTERY_POLL_MS ? batteryPercent : -1;
	}

	public static boolean isAndroid() {
		return ANDROID;
	}

	public static boolean anyAvailable() {
		return !Float.isNaN(cpuTemperature()) || !Float.isNaN(gpuTemperature()) || !Float.isNaN(deviceTemperature());
	}

	/** CPU temperature from which the game should stop raising quality. */
	public static float cpuHot() {
		return ANDROID ? 80f : 90f;
	}

	public static float gpuHot() {
		return ANDROID ? 80f : 85f;
	}

	public static float deviceHot() {
		return deviceIsBattery ? 42f : 44f;
	}

	public static boolean isHot() {
		return over(cpuTemperature(), cpuHot()) || over(gpuTemperature(), gpuHot()) || over(deviceTemperature(), deviceHot());
	}

	/** Within a few degrees of a limit: quality is not raised, nothing is lowered because of it. */
	public static boolean isWarm() {
		return over(cpuTemperature(), cpuHot() - WARM_MARGIN) || over(gpuTemperature(), gpuHot() - WARM_MARGIN)
				|| over(deviceTemperature(), deviceHot() - 2f);
	}

	private static boolean over(float v, float limit) {
		return !Float.isNaN(v) && v >= limit;
	}

	// ------------------------------------------------------------------ worker

	private static void run() {
		List<Source> sources;
		boolean nvidia;
		Path capacity = null;
		try {
			sources = discover();
			nvidia = !ANDROID && nvidiaSmi() != null;
			for (Path p : BATTERY_CAPACITY) {
				if (readPercent(p) >= 0) {
					capacity = p;
					break;
				}
			}
		} catch (Throwable t) {
			// unexpected platform behaviour: temperatures simply stay unknown
			Nitrogenium.LOGGER.info("[Nitrogenium] Temperature sensors unavailable ({})", t.toString());
			return;
		}
		Nitrogenium.LOGGER.info("[Nitrogenium] Temperature sensors: {} readable{}", sources.size(),
				nvidia ? " + nvidia-smi" : "");
		if (sources.isEmpty() && !nvidia && capacity == null) return;
		long lastNvidia = 0;
		long lastBattery = 0;
		int nvidiaFailures = 0;
		while (true) {
			float cpu = Float.NaN, gpu = Float.NaN, skin = Float.NaN, battery = Float.NaN;
			for (int i = sources.size() - 1; i >= 0; i--) {
				Source s = sources.get(i);
				long t0 = System.nanoTime();
				Float c = read(s);
				if (System.nanoTime() - t0 > SLOW_READ_NANOS) {
					if (++s.slowReads >= 2) {
						sources.remove(i);
						Nitrogenium.LOGGER.info("[Nitrogenium] Temperature sensor {} is slow to read, no longer polled", s.file());
						continue;
					}
				} else {
					s.slowReads = 0;
				}
				if (c == null) continue;
				switch (s.kind()) {
					case CPU -> cpu = max(cpu, c);
					case GPU -> gpu = max(gpu, c);
					case SKIN -> skin = max(skin, c);
					case BATTERY -> battery = max(battery, c);
				}
			}
			if (nvidia && System.currentTimeMillis() - lastNvidia >= 4000) {
				lastNvidia = System.currentTimeMillis();
				Float g = nvidiaSmi();
				if (g == null) {
					// one failed query (driver busy) is retried; three in a row and the tool is left alone
					if (++nvidiaFailures >= 3) nvidia = false;
				} else {
					nvidiaFailures = 0;
					gpu = max(gpu, g);
				}
			} else if (nvidia && !Float.isNaN(gpuC)) {
				gpu = max(gpu, gpuC);
			}
			cpuC = cpu;
			gpuC = gpu;
			deviceIsBattery = !Float.isNaN(battery);
			deviceC = deviceIsBattery ? battery : skin;
			if (capacity != null && System.currentTimeMillis() - lastBattery >= BATTERY_POLL_MS) {
				lastBattery = System.currentTimeMillis();
				int pct = readPercent(capacity);
				batteryPercent = pct;
				if (pct < 0) capacity = null; // went away (unplugged laptop battery): stop asking
			}
			updatedMs = System.currentTimeMillis();
			if (sources.isEmpty() && !nvidia && capacity == null) return;
			try {
				Thread.sleep(POLL_MS);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private static float max(float a, float b) {
		return Float.isNaN(a) ? b : Math.max(a, b);
	}

	private static List<Source> discover() {
		List<Source> list = new ArrayList<>();
		Path thermal = Path.of("/sys/class/thermal");
		if (Files.isDirectory(thermal)) {
			try (DirectoryStream<Path> dirs = Files.newDirectoryStream(thermal, "thermal_zone*")) {
				for (Path dir : dirs) {
					String type = readLine(dir.resolve("type"));
					if (type == null) continue;
					String t = type.toLowerCase(Locale.ROOT);
					Kind kind;
					if (t.contains("gpu")) kind = Kind.GPU;
					else if (t.contains("battery")) kind = Kind.BATTERY;
					else if (t.contains("skin") || t.contains("quiet") || t.contains("xo_therm")) kind = Kind.SKIN;
					else if (t.contains("cpu") || t.contains("soc") || t.contains("tsens") || t.contains("cluster")
							|| t.contains("big") || t.contains("x86_pkg") || t.contains("acpitz") || t.contains("apc")) kind = Kind.CPU;
					else continue;
					Source s = new Source(dir.resolve("temp"), kind, 0f);
					if (read(s) != null) list.add(s);
				}
			} catch (IOException | RuntimeException ignored) {
				// not readable
			}
		}
		Path battery = Path.of("/sys/class/power_supply/battery/temp");
		Source bat = new Source(battery, Kind.BATTERY, 10f);
		if (read(bat) != null) list.add(bat);

		Path hwmon = Path.of("/sys/class/hwmon");
		if (Files.isDirectory(hwmon)) {
			try (DirectoryStream<Path> dirs = Files.newDirectoryStream(hwmon)) {
				for (Path dir : dirs) {
					String name = readLine(dir.resolve("name"));
					if (name == null) continue;
					String n = name.toLowerCase(Locale.ROOT);
					Kind kind;
					if (n.equals("k10temp") || n.equals("coretemp") || n.equals("zenpower") || n.equals("cpu_thermal")) kind = Kind.CPU;
					else if (n.equals("amdgpu") || n.equals("nouveau") || n.equals("radeon")) kind = Kind.GPU;
					else continue;
					try (DirectoryStream<Path> inputs = Files.newDirectoryStream(dir, "temp*_input")) {
						for (Path in : inputs) {
							Source s = new Source(in, kind, 0f);
							if (read(s) != null) list.add(s);
						}
					}
				}
			} catch (IOException | RuntimeException ignored) {
				// not readable
			}
		}
		return list;
	}

	/** Sensor file contents; the worker thread is the only reader, so one small buffer is reused. */
	private static final byte[] READ_BUF = new byte[64];

	/**
	 * First line of a small sysfs file. Each sensor is read every 2 s; a BufferedReader per read
	 * allocated ~24 KB of buffers each time, this reads straight into {@link #READ_BUF}.
	 */
	private static String readSmall(Path p) {
		try (java.io.InputStream in = Files.newInputStream(p)) {
			int n = 0;
			while (n < READ_BUF.length) {
				int r = in.read(READ_BUF, n, READ_BUF.length - n);
				if (r <= 0) break;
				n += r;
			}
			int end = 0;
			while (end < n && READ_BUF[end] != '\n' && READ_BUF[end] != '\r') end++;
			return new String(READ_BUF, 0, end, StandardCharsets.US_ASCII);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static int readPercent(Path p) {
		String line = readSmall(p);
		if (line == null) return -1;
		try {
			int v = Integer.parseInt(line.trim());
			return v >= 0 && v <= 100 ? v : -1;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static Float read(Source s) {
		String line = readSmall(s.file());
		if (line == null) return null;
		try {
			float v = Float.parseFloat(line.trim());
			if (s.divisor() > 0) v /= s.divisor();
			else if (v > 1000f) v /= 1000f; // millidegrees
			return (v > -40f && v < 150f) ? v : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * GPU temperature from nvidia-smi, or null. Waits for the process with a timeout first and only
	 * then reads its output: the answer is a few bytes, far below the pipe buffer, so the process
	 * never blocks on a full pipe, and a hung driver can no longer stall the worker inside
	 * {@code readLine()} (the old order read first and only then applied the timeout).
	 */
	private static Float nvidiaSmi() {
		Process p = null;
		try {
			p = new ProcessBuilder("nvidia-smi", "--query-gpu=temperature.gpu", "--format=csv,noheader,nounits")
					.redirectErrorStream(true).start();
			p.getOutputStream().close();
			if (!p.waitFor(NVIDIA_TIMEOUT_MS, TimeUnit.MILLISECONDS)) return null;
			if (p.exitValue() != 0) return null;
			String line;
			try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.US_ASCII))) {
				line = r.readLine();
			}
			if (line == null) return null;
			// several GPUs: one line each, the first is enough for the HUD
			float v = Float.parseFloat(line.trim());
			return v > 0 && v < 150 ? v : null;
		} catch (IOException | NumberFormatException | SecurityException e) {
			return null;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} finally {
			if (p != null && p.isAlive()) {
				// wrapper scripts (some distributions) leave children behind otherwise
				p.descendants().forEach(ProcessHandle::destroyForcibly);
				p.destroyForcibly();
			}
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
