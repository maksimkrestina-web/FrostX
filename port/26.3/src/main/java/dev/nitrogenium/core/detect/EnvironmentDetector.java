package dev.nitrogenium.core.detect;

import dev.nitrogenium.Nitrogenium;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLCapabilities;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * Detects launcher, CPU/SoC, RAM, GL translation layer and GPU vendor.
 * <p>
 * Phase 1 ({@link #detectEarly()}) runs from the client entrypoint and only reads JVM
 * properties, environment variables and Linux/Android sysfs files. Phase 2 ({@link #probeGl()})
 * must run on the render thread with a current GL context.
 */
public final class EnvironmentDetector {
	private static volatile EnvironmentInfo current;

	private EnvironmentDetector() {
	}

	public static EnvironmentInfo get() {
		EnvironmentInfo info = current;
		if (info == null) {
			info = detectEarly();
		}
		return info;
	}

	public static synchronized EnvironmentInfo detectEarly() {
		if (current != null) return current;

		String haystack = buildHaystack();
		boolean android = isAndroid(haystack);
		Launcher launcher = Launcher.match(haystack, android);
		String arch = System.getProperty("os.arch", "unknown").toLowerCase(Locale.ROOT);
		int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
		int bigCores = countBigCores(cores);
		long heapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
		long ramMb = readMemTotalMb();
		String soc = readSoc();

		// Launchers export the chosen renderer before the GL context exists (POJAV_RENDERER and
		// fork-specific *_RENDERER variables, or the GL library name).
		GraphicsBackend backend = GraphicsBackend.UNKNOWN;
		try {
			for (Map.Entry<String, String> e : System.getenv().entrySet()) {
				String key = e.getKey().toUpperCase(Locale.ROOT);
				if (key.contains("RENDERER") || key.equals("LIBGL_NAME")) {
					GraphicsBackend b = GraphicsBackend.match(e.getValue());
					if (b != GraphicsBackend.UNKNOWN) {
						backend = b;
						break;
					}
				}
			}
		} catch (SecurityException ignored) {
			// not fatal
		}
		if (!android && backend == GraphicsBackend.UNKNOWN) backend = GraphicsBackend.DESKTOP_GL;

		DriverProfile driver = android ? DriverProfile.MOBILE_SAFE : DriverProfile.DESKTOP_DEFAULT;
		current = new EnvironmentInfo(launcher, android, arch, cores, bigCores, soc, heapMb, ramMb, backend,
				GpuVendor.UNKNOWN, "", "", "", false, driver);
		Nitrogenium.LOGGER.info("[Nitrogenium] Environment: launcher={}, android={}, arch={}, cores={} (big {}), soc={}, heap={} MB, ram={} MB, renderer hint={}",
				launcher.displayName(), android, arch, cores, bigCores, soc, heapMb, ramMb, backend.displayName());
		return current;
	}

	/** Render thread only: reads GL strings/capabilities and derives driver workarounds. */
	public static synchronized EnvironmentInfo probeGl() {
		EnvironmentInfo early = get();
		if (early.glProbed()) return early;

		String renderer = "";
		String vendor = "";
		String version = "";
		boolean mdi = false;
		boolean bufferStorage = false;
		if (!dev.nitrogenium.compat.GlContext.detect()) {
			try {
				renderer = nullToEmpty(com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().name());
			} catch (Throwable t) {
				// the name is only used for the vendor and the log
			}
			GpuVendor vk = GpuVendor.match(renderer);
			current = early.withGl(GraphicsBackend.VULKAN, vk, renderer, vendor, version,
					DriverProfile.derive(early.android(), GraphicsBackend.VULKAN, vk, false, false));
			Nitrogenium.LOGGER.info("[Nitrogenium] Rendering with Vulkan ('{}'): built-in shaders, render scale and light overlay need OpenGL and stay off",
					renderer);
			return current;
		}
		try {
			renderer = nullToEmpty(GL11.glGetString(GL11.GL_RENDERER));
			vendor = nullToEmpty(GL11.glGetString(GL11.GL_VENDOR));
			version = nullToEmpty(GL11.glGetString(GL11.GL_VERSION));
			GLCapabilities caps = GL.getCapabilities();
			mdi = caps.GL_ARB_multi_draw_indirect || caps.OpenGL43;
			bufferStorage = caps.GL_ARB_buffer_storage || caps.OpenGL44;
		} catch (Throwable t) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] GL probe failed, keeping conservative driver profile", t);
		}

		GraphicsBackend backend = GraphicsBackend.match(renderer + ' ' + version + ' ' + vendor);
		if (backend == GraphicsBackend.UNKNOWN) {
			backend = early.backend() != GraphicsBackend.UNKNOWN ? early.backend()
					: (early.android() ? GraphicsBackend.UNKNOWN : GraphicsBackend.DESKTOP_GL);
		}
		GpuVendor gpu = GpuVendor.match(renderer + ' ' + vendor);
		if (gpu == GpuVendor.UNKNOWN && early.android()) {
			gpu = GpuVendor.match(early.soc());
		}

		DriverProfile driver = DriverProfile.derive(early.android(), backend, gpu, mdi, bufferStorage);
		current = early.withGl(backend, gpu, renderer, vendor, version, driver);
		Nitrogenium.LOGGER.info("[Nitrogenium] GL: renderer='{}', vendor='{}', version='{}' -> backend={}, gpu={}, workarounds: {}",
				renderer, vendor, version, backend.displayName(), gpu.displayName(), driver.reason());
		return current;
	}

	// ------------------------------------------------------------------------------------------

	private static String buildHaystack() {
		StringBuilder sb = new StringBuilder(4096);
		try {
			for (Map.Entry<String, String> e : System.getenv().entrySet()) {
				sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
			}
		} catch (SecurityException ignored) {
			// not fatal
		}
		for (String key : new String[]{"java.home", "user.dir", "user.home", "java.library.path",
				"sun.boot.library.path", "java.io.tmpdir", "java.vendor", "java.vm.name"}) {
			String v = System.getProperty(key);
			if (v != null) sb.append(key).append('=').append(v).append('\n');
		}
		return sb.toString().toLowerCase(Locale.ROOT);
	}

	private static boolean isAndroid(String haystack) {
		if (System.getenv("ANDROID_ROOT") != null || System.getenv("ANDROID_DATA") != null) return true;
		if (Files.exists(Path.of("/system/build.prop"))) return true;
		return haystack.contains("/data/user/0/") || haystack.contains("/data/data/")
				|| haystack.contains("/storage/emulated/");
	}

	private static long readMemTotalMb() {
		try (BufferedReader r = Files.newBufferedReader(Path.of("/proc/meminfo"), StandardCharsets.US_ASCII)) {
			String line;
			while ((line = r.readLine()) != null) {
				if (line.startsWith("MemTotal:")) {
					String digits = line.replaceAll("[^0-9]", "");
					return digits.isEmpty() ? -1 : Long.parseLong(digits) / 1024L;
				}
			}
		} catch (IOException | RuntimeException ignored) {
			// not Linux or not readable
		}
		return -1;
	}

	private static String readSoc() {
		String machine = readFirstLine(Path.of("/sys/devices/soc0/machine"));
		if (machine != null && !machine.isBlank()) return machine.trim();
		try (BufferedReader r = Files.newBufferedReader(Path.of("/proc/cpuinfo"), StandardCharsets.US_ASCII)) {
			String line;
			String model = null;
			while ((line = r.readLine()) != null) {
				int colon = line.indexOf(':');
				if (colon < 0) continue;
				String key = line.substring(0, colon).trim();
				if (key.equals("Hardware")) return line.substring(colon + 1).trim();
				if (model == null && key.equals("model name")) model = line.substring(colon + 1).trim();
			}
			if (model != null) return model;
		} catch (IOException | RuntimeException ignored) {
			// not readable
		}
		return "unknown";
	}

	/** Counts "performance" cores on big.LITTLE SoCs (max frequency >= 80% of the fastest core). */
	private static int countBigCores(int cores) {
		long[] freqs = new long[cores];
		long max = 0;
		int read = 0;
		for (int i = 0; i < cores; i++) {
			String v = readFirstLine(Path.of("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"));
			if (v == null) continue;
			try {
				freqs[i] = Long.parseLong(v.trim());
				max = Math.max(max, freqs[i]);
				read++;
			} catch (NumberFormatException ignored) {
				// skip
			}
		}
		if (read == 0 || max == 0) return cores;
		int big = 0;
		for (long f : freqs) {
			if (f >= max * 8 / 10) big++;
		}
		return Math.max(1, big);
	}

	static String readFirstLine(Path p) {
		try (BufferedReader r = Files.newBufferedReader(p, StandardCharsets.US_ASCII)) {
			return r.readLine();
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static String nullToEmpty(String s) {
		return s == null ? "" : s;
	}
}
