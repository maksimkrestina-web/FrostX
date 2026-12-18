package dev.nitrogenium.core.jvm;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Garbage-collector tuning for PojavLauncher-family launchers (Amethyst, Pojav, Zalith, MojoLauncher).
 * <p>
 * GC settings cannot change inside a running JVM, but these launchers start the game with the
 * per-profile {@code javaArgs} stored in {@code .minecraft/launcher_profiles.json}. Nitrogenium writes its
 * tuned G1 flags there, so they are active from the next launch. Only Nitrogenium's own flags are added
 * or removed; any other arguments in the profile are kept. A backup of the original file is made
 * once. Turning the option off removes the flags again.
 */
public final class JvmTuner {
	public enum Status { NOT_SUPPORTED, ACTIVE, APPLIES_AFTER_RESTART, DISABLED, FAILED }

	/** Prefixes of every flag Nitrogenium manages (so old values are replaced, not duplicated). */
	private static final String[] MANAGED = {
			"-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=", "-XX:G1NewSizePercent=",
			"-XX:G1MaxNewSizePercent=", "-XX:G1HeapRegionSize=", "-XX:G1ReservePercent=", "-XX:ParallelGCThreads=",
			"-XX:ConcGCThreads=", "-XX:+ParallelRefProcEnabled"};
	private static final String MARKER = "-XX:MaxGCPauseMillis=40";

	private static volatile Status status = Status.NOT_SUPPORTED;

	private JvmTuner() {
	}

	public static Status status() {
		return status;
	}

	static List<String> tunedFlags(EnvironmentInfo env) {
		int parallel = Math.max(2, Math.min(4, env.bigCores()));
		int concurrent = Math.max(1, parallel / 2);
		return List.of("-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", MARKER,
				"-XX:G1NewSizePercent=10", "-XX:G1MaxNewSizePercent=25", "-XX:G1HeapRegionSize=4M",
				"-XX:G1ReservePercent=15", "-XX:ParallelGCThreads=" + parallel, "-XX:ConcGCThreads=" + concurrent,
				"-XX:+ParallelRefProcEnabled");
	}

	/** Runs once at startup on a background thread. */
	public static void applyAsync(EnvironmentInfo env) {
		Thread t = new Thread(() -> {
			try {
				apply(env);
			} catch (Throwable e) {
				status = Status.FAILED;
				Nitrogenium.LOGGER.warn("[Nitrogenium] JVM tuning failed", e);
			}
		}, "Nitrogenium-JvmTuner");
		t.setDaemon(true);
		t.start();
	}

	private static void apply(EnvironmentInfo env) throws Exception {
		boolean active = ManagementFactory.getRuntimeMXBean().getInputArguments().contains(MARKER);
		String gameDir = System.getProperty("pojav.path.minecraft");
		if (!env.android() || gameDir == null) {
			status = Status.NOT_SUPPORTED;
			return;
		}
		Path file = Path.of(gameDir, "launcher_profiles.json");
		String versionId = currentVersionId();
		if (!Files.isRegularFile(file) || versionId == null) {
			status = Status.NOT_SUPPORTED;
			Nitrogenium.LOGGER.info("[Nitrogenium] JVM tuning: launcher profile file or version id not found");
			return;
		}
		boolean enable = NitrogeniumConfig.get().jvmTuning;

		JsonObject root;
		try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			root = JsonParser.parseReader(r).getAsJsonObject();
		}
		JsonElement profilesEl = root.get("profiles");
		if (profilesEl == null || !profilesEl.isJsonObject()) {
			status = Status.NOT_SUPPORTED;
			return;
		}

		boolean changed = false;
		int matched = 0;
		List<String> flags = tunedFlags(env);
		for (Map.Entry<String, JsonElement> e : profilesEl.getAsJsonObject().entrySet()) {
			if (!e.getValue().isJsonObject()) continue;
			JsonObject profile = e.getValue().getAsJsonObject();
			JsonElement version = profile.get("lastVersionId");
			if (version == null || !version.isJsonPrimitive() || !matchesVersion(version.getAsString(), versionId)) continue;
			matched++;
			String before = profile.has("javaArgs") && !profile.get("javaArgs").isJsonNull()
					? profile.get("javaArgs").getAsString() : "";
			if (before.isBlank()) {
				// An empty profile value means the launcher's global "JVM arguments" are used; keep them.
				before = globalLauncherArgs(gameDir);
			}
			String after = rewrite(before, enable, flags);
			if (!after.equals(before.trim())) {
				profile.addProperty("javaArgs", after);
				changed = true;
			}
		}

		if (matched == 0) {
			status = Status.NOT_SUPPORTED;
			Nitrogenium.LOGGER.info("[Nitrogenium] JVM tuning: no launcher profile uses version {}", versionId);
			return;
		}
		if (changed) {
			Path backup = file.resolveSibling("launcher_profiles.json.nitrogenium-backup");
			boolean hadBackup = Files.exists(file.resolveSibling("launcher_profiles.json.frostx-backup"));
			if (!Files.exists(backup) && !hadBackup) Files.copy(file, backup);
			Path tmp = file.resolveSibling("launcher_profiles.json.nitrogenium-tmp");
			Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
			try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				gson.toJson(root, w);
			}
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}

		if (!enable) status = Status.DISABLED;
		else status = active ? Status.ACTIVE : Status.APPLIES_AFTER_RESTART;
		Nitrogenium.LOGGER.info("[Nitrogenium] JVM tuning for {} profile(s) of {}: {}{}", matched, versionId, status,
				changed ? " (launcher profile updated)" : "");
	}

	/**
	 * The game is started with {@code --version 1.21.11}, while launcher profiles name the installed
	 * loader version ({@code fabric-loader-0.20.1-1.21.11}); both refer to this game.
	 */
	static boolean matchesVersion(String profileVersion, String versionId) {
		if (profileVersion.equals(versionId)) return true;
		String p = profileVersion.toLowerCase(java.util.Locale.ROOT);
		boolean loader = p.contains("fabric") || p.contains("quilt");
		return loader && (p.endsWith("-" + versionId) || p.endsWith(" " + versionId) || p.endsWith(versionId));
	}

	/** Removes Nitrogenium-managed flags from a javaArgs string and, if enabled, appends the tuned set. */
	static String rewrite(String before, boolean enable, List<String> flags) {
		List<String> args = new ArrayList<>();
		for (String token : before.trim().split("\\s+")) {
			if (!token.isEmpty() && !isManaged(token)) args.add(token);
		}
		if (enable) args.addAll(flags);
		return String.join(" ", args);
	}

	private static boolean isManaged(String token) {
		for (String m : MANAGED) {
			if (m.endsWith("=") ? token.startsWith(m) : token.equals(m)) return true;
		}
		return false;
	}

	/**
	 * Reads the launcher-wide JVM arguments ("javaArgs" in the app's default shared preferences).
	 * The game runs inside the launcher's process, so its private data directory is readable.
	 */
	private static String globalLauncherArgs(String gameDir) {
		try {
			java.util.regex.Matcher pkg = java.util.regex.Pattern.compile("Android/data/([^/]+)/").matcher(gameDir);
			if (!pkg.find()) return "";
			String name = pkg.group(1);
			for (String base : new String[]{"/data/data/", "/data/user/0/"}) {
				Path prefs = Path.of(base + name, "shared_prefs", name + "_preferences.xml");
				if (!Files.isReadable(prefs)) continue;
				String xml = Files.readString(prefs, StandardCharsets.UTF_8);
				java.util.regex.Matcher m = java.util.regex.Pattern
						.compile("<string name=\"javaArgs\">(.*?)</string>", java.util.regex.Pattern.DOTALL).matcher(xml);
				if (m.find()) {
					return m.group(1).replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
							.replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&");
				}
				return "";
			}
		} catch (Throwable ignored) {
			// not readable: start from an empty argument list
		}
		return "";
	}

	private static String currentVersionId() {
		String[] args = FabricLoader.getInstance().getLaunchArguments(false);
		for (int i = 0; i < args.length - 1; i++) {
			if ("--version".equals(args[i])) return args[i + 1];
		}
		return null;
	}
}
