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
 * <p>
 * Only flags the running JVM actually knows are written: the tuner stays off on JVMs that are not
 * HotSpot (OpenJ9 and others treat these {@code -XX} flags differently), and every flag is checked
 * against the running VM through {@code HotSpotDiagnosticMXBean} where that is available, so a JRE
 * that dropped or never had a flag cannot be left unable to start. Nitrogenium never calls
 * {@code System.gc()}: a forced full collection is exactly the long freeze this tuning avoids.
 */
public final class JvmTuner {
	public enum Status { NOT_SUPPORTED, ACTIVE, APPLIES_AFTER_RESTART, DISABLED, FAILED, OTHER_COLLECTOR }

	/** Prefixes of every flag Nitrogenium manages (so old values are replaced, not duplicated). */
	private static final String[] MANAGED = {
			"-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=", "-XX:G1NewSizePercent=",
			"-XX:G1MaxNewSizePercent=", "-XX:G1HeapRegionSize=", "-XX:G1ReservePercent=", "-XX:ParallelGCThreads=",
			"-XX:ConcGCThreads=", "-XX:+ParallelRefProcEnabled", "-XX:MaxTenuringThreshold="};
	private static final String MARKER = "-XX:MaxGCPauseMillis=40";
	/**
	 * Collectors other than G1. The JVM refuses to start when two are selected ("Conflicting collector
	 * combinations in option list"), so the tuned G1 flags are never added next to one of these.
	 */
	private static final java.util.Set<String> OTHER_COLLECTORS = java.util.Set.of(
			"-XX:+UseZGC", "-XX:+UseShenandoahGC", "-XX:+UseParallelGC", "-XX:+UseParallelOldGC",
			"-XX:+UseSerialGC", "-XX:+UseEpsilonGC", "-XX:+UseConcMarkSweepGC");
	/**
	 * Profile key holding the exact javaArgs Nitrogenium wrote into a profile that had none (the
	 * profile then mirrors the launcher's global arguments plus the tuned flags). While the profile
	 * still holds that string it is rebuilt from the current global arguments on every launch, and
	 * cleared again when tuning is off. If the user edits the profile, the strings differ and the
	 * profile is treated as the user's own from then on.
	 */
	static final String MIRROR_KEY = "nitrogeniumMirroredJavaArgs";
	/**
	 * Experimental flags: a VM without {@code -XX:+UnlockExperimentalVMOptions} hides them from
	 * {@code getVMOption}, so their absence there proves nothing. They exist in every HotSpot G1
	 * since JDK 9.
	 */
	private static final java.util.Set<String> EXPERIMENTAL = java.util.Set.of("G1NewSizePercent", "G1MaxNewSizePercent");

	private static volatile Status status = Status.NOT_SUPPORTED;

	private JvmTuner() {
	}

	public static Status status() {
		return status;
	}

	/**
	 * Space for new objects, in MB. A pause lasts as long as it takes to copy what is still alive there,
	 * so its size, not the pause goal, sets the longest pause: a goal of 40 ms cannot be met when the
	 * young generation is not allowed to shrink. Phone logs showed pauses of 31-62 ms with 210-520 MB.
	 */
	private static final int YOUNG_MB = 170;

	/** Largest young generation in percent of the heap; the smallest is half of it. */
	static int youngPercent(long heapMb) {
		return heapMb <= 0 ? 8 : (int) Math.max(4, Math.min(20, Math.round(YOUNG_MB * 100.0 / heapMb)));
	}

	static List<String> tunedFlags(EnvironmentInfo env) {
		return tunedFlags(env, Runtime.getRuntime().maxMemory() >> 20);
	}

	static List<String> tunedFlags(EnvironmentInfo env, long heapMb) {
		int young = youngPercent(heapMb);
		int parallel = Math.max(2, Math.min(4, env.bigCores()));
		int concurrent = Math.max(1, parallel / 2);
		return List.of("-XX:+UnlockExperimentalVMOptions", "-XX:+UseG1GC", MARKER,
				"-XX:G1NewSizePercent=" + young / 2, "-XX:G1MaxNewSizePercent=" + young, "-XX:G1HeapRegionSize=4M",
				"-XX:G1ReservePercent=15", "-XX:ParallelGCThreads=" + parallel, "-XX:ConcGCThreads=" + concurrent,
				"-XX:+ParallelRefProcEnabled",
				// survivors are copied once, not up to 15 times
				"-XX:MaxTenuringThreshold=1");
	}

	/** Name of an {@code -XX} flag ({@code -XX:+UseG1GC} and {@code -XX:MaxGCPauseMillis=40} give UseG1GC, MaxGCPauseMillis), or null. */
	static String flagName(String flag) {
		if (!flag.startsWith("-XX:")) return null;
		String rest = flag.substring(4);
		if (rest.startsWith("+") || rest.startsWith("-")) return rest.substring(1);
		int eq = rest.indexOf('=');
		return eq > 0 ? rest.substring(0, eq) : rest;
	}

	/**
	 * The flags the running VM accepts. {@code known} answers whether the VM has a flag of that name,
	 * or is null when that cannot be asked (no java.management on some Android JREs): then the list
	 * stays as it is, since every flag in it exists in all HotSpot versions Minecraft 1.21 runs on.
	 * Experimental flags are kept without asking (see {@link #EXPERIMENTAL}).
	 */
	static List<String> supportedFlags(List<String> flags, java.util.function.Predicate<String> known) {
		if (known == null) return flags;
		List<String> out = new ArrayList<>(flags.size());
		for (String f : flags) {
			String name = flagName(f);
			if (name == null || EXPERIMENTAL.contains(name) || known.test(name)) out.add(f);
		}
		return out;
	}

	/** Whether the running VM is HotSpot, the only VM these flags are written for. */
	static boolean hotSpot(String vmName) {
		if (vmName == null) return false;
		String n = vmName.toLowerCase(java.util.Locale.ROOT);
		return (n.contains("hotspot") || n.contains("openjdk")) && !n.contains("openj9") && !n.contains("j9");
	}

	/** Asks the running VM for a flag; null when the diagnostic bean is not available. */
	private static java.util.function.Predicate<String> runningVmFlags() {
		try {
			com.sun.management.HotSpotDiagnosticMXBean bean =
					ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);
			if (bean == null) return null;
			return name -> {
				try {
					bean.getVMOption(name);
					return true;
				} catch (IllegalArgumentException e) {
					return false;
				}
			};
		} catch (Throwable t) {
			return null;
		}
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
		String vmName = System.getProperty("java.vm.name");
		boolean hotSpot = hotSpot(vmName);
		if (enable && !hotSpot) {
			// still clean up flags an earlier run wrote, but add nothing
			Nitrogenium.LOGGER.info("[Nitrogenium] JVM tuning: {} is not HotSpot, G1 flags are not written", vmName);
		}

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
		String conflict = null;
		List<String> flags = supportedFlags(tunedFlags(env), runningVmFlags());
		// every flag, not only the marker: after an update the old values still run until the next launch
		boolean active = ManagementFactory.getRuntimeMXBean().getInputArguments().containsAll(flags);
		if (!flags.contains(MARKER) || !flags.contains("-XX:+UseG1GC")) hotSpot = false;
		// a collector the launcher adds on its own (not stored in any profile) shows up here
		String runtimeCollector = otherCollector(ManagementFactory.getRuntimeMXBean().getInputArguments());
		String[] globalArgs = {null};
		java.util.function.Supplier<String> global = () -> {
			if (globalArgs[0] == null) globalArgs[0] = globalLauncherArgs(gameDir).trim();
			return globalArgs[0];
		};
		for (Map.Entry<String, JsonElement> e : profilesEl.getAsJsonObject().entrySet()) {
			if (!e.getValue().isJsonObject()) continue;
			JsonObject profile = e.getValue().getAsJsonObject();
			JsonElement version = profile.get("lastVersionId");
			if (version == null || !version.isJsonPrimitive() || !matchesVersion(version.getAsString(), versionId)) continue;
			matched++;
			ProfileUpdate update = updateProfile(profile, global, enable && hotSpot, flags, runtimeCollector);
			changed |= update.changed();
			if (update.otherCollector() != null && conflict == null) conflict = update.otherCollector();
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
		else if (!hotSpot) status = Status.NOT_SUPPORTED;
		else if (conflict != null) {
			status = Status.OTHER_COLLECTOR;
			Nitrogenium.LOGGER.warn("[Nitrogenium] JVM tuning skipped: the launcher arguments select another garbage collector ({})", conflict);
		} else status = active ? Status.ACTIVE : Status.APPLIES_AFTER_RESTART;
		Nitrogenium.LOGGER.info("[Nitrogenium] JVM tuning for {} profile(s) of {}: {}{}", matched, versionId, status,
				changed ? " (launcher profile updated)" : "");
	}

	/** What {@link #updateProfile} did to one launcher profile. */
	record ProfileUpdate(boolean changed, String otherCollector) {
	}

	/**
	 * Rewrites one launcher profile's {@code javaArgs} in place.
	 * <ul>
	 *   <li>Own arguments (the user typed them): Nitrogenium's flags are replaced, everything else is kept.</li>
	 *   <li>No arguments, or the exact string Nitrogenium wrote before ({@link #MIRROR_KEY}): the profile
	 *       mirrors the launcher's global arguments, rebuilt from their current value every launch.</li>
	 *   <li>Another collector selected (in the arguments or in the running JVM): the tuned flags are not
	 *       added, and Nitrogenium's own flags are removed.</li>
	 *   <li>Tuning off, or not possible, on a mirroring profile: the profile goes back to empty.</li>
	 * </ul>
	 */
	static ProfileUpdate updateProfile(JsonObject profile, java.util.function.Supplier<String> globalArgs, boolean enable,
			List<String> flags, String runtimeCollector) {
		boolean changed = false;
		String own = stringOrEmpty(profile, "javaArgs").trim();
		String mirrored = profile.has(MIRROR_KEY) ? stringOrEmpty(profile, MIRROR_KEY).trim() : null;
		boolean mirror = own.isEmpty() || own.equals(mirrored);
		if (mirrored != null && !mirror) {
			// the user changed the profile's arguments since Nitrogenium wrote them: they are theirs now
			profile.remove(MIRROR_KEY);
			mirrored = null;
			changed = true;
		}
		if (!mirror && mirrored == null) {
			// written by an older Nitrogenium: a copy of the global arguments plus the tuned flags
			mirror = rewrite(own, false, flags).equals(rewrite(globalArgs.get(), false, flags));
		}
		// An empty profile value means the launcher's global "JVM arguments" are used; keep them.
		String before = mirror ? globalArgs.get() : own;
		String collector = otherCollector(tokens(before));
		if (collector == null) collector = runtimeCollector;
		boolean tune = enable && collector == null;
		String after = rewrite(before, tune, flags);
		if (mirror && !tune) {
			// nothing of Nitrogenium's is needed: hand the profile back to the launcher's global arguments
			if (!own.isEmpty() || mirrored != null) {
				profile.remove("javaArgs");
				profile.remove(MIRROR_KEY);
				changed = true;
			}
		} else if (mirror) {
			if (!after.equals(own) || !after.equals(mirrored)) {
				profile.addProperty("javaArgs", after);
				profile.addProperty(MIRROR_KEY, after);
				changed = true;
			}
		} else if (!after.equals(own)) {
			profile.addProperty("javaArgs", after);
			changed = true;
		}
		return new ProfileUpdate(changed, collector);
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

	/** The first non-G1 collector flag among {@code args}, or null. */
	static String otherCollector(Iterable<String> args) {
		for (String a : args) {
			if (OTHER_COLLECTORS.contains(a.trim())) return a.trim();
		}
		return null;
	}

	static List<String> tokens(String args) {
		List<String> out = new ArrayList<>();
		for (String token : args.trim().split("\\s+")) {
			if (!token.isEmpty()) out.add(token);
		}
		return out;
	}

	private static String stringOrEmpty(JsonObject o, String key) {
		JsonElement v = o.get(key);
		return v != null && v.isJsonPrimitive() ? v.getAsString() : "";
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
