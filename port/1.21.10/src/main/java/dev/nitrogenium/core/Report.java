package dev.nitrogenium.core;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.bench.BenchResult;
import dev.nitrogenium.bench.Benchmark;
import dev.nitrogenium.bench.BenchmarkScreen;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import dev.nitrogenium.core.jvm.JvmTuner;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.terrain.DrawChoice;
import dev.nitrogenium.terrain.Terrain;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Everything needed to look into a bug, as one text: device, settings that were changed, mods, the end of the log. Goes into
 * the clipboard and nowhere else. Names, folders with names in them, addresses and keys are taken out.
 */
public final class Report {
	/** A phone's clipboard takes about a megabyte; a message much less. */
	private static final int LOG = 30_000, LINES = 60_000;
	private static final Pattern HOME = Pattern.compile("(?i)([/\\\\](?:users|home)[/\\\\])[^/\\\\\\s:\"']+");
	private static final Pattern IP = Pattern.compile("\\b\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?\\b");
	private static final Pattern SERVER = Pattern.compile("(?i)(connecting to|resolve server|disconnected from|server address:?)\\s+\\S+(?:,? \\d+)?");
	private static final Pattern KEY = Pattern.compile("(?i)((?:token|session|password|secret)[\"' ]*[:=][\"' ]*)[^\\s,\"']+");
	private static final Pattern LONG = Pattern.compile("\\b[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{10,}\\b");
	private static final Pattern UUID = Pattern.compile("(?i)\\b[0-9a-f]{8}-?(?:[0-9a-f]{4}-?){3}[0-9a-f]{12}\\b");
	private static final Pattern CHAT = Pattern.compile("(?m)^.*\\[CHAT\\].*\\R?");

	private static long copiedAt;

	private Report() {
	}

	/** Render thread. */
	public static void copy() {
		Minecraft client = Minecraft.getInstance();
		client.keyboardHandler.setClipboard(dev.nitrogenium.egg.Eggs.report(text(client)));
		copiedAt = System.currentTimeMillis();
	}

	public static boolean justCopied() {
		return System.currentTimeMillis() - copiedAt < 4000;
	}

	public static String text(Minecraft client) {
		EnvironmentInfo e = EnvironmentDetector.get();
		StringBuilder s = new StringBuilder("Nitrogenium ").append(version(Nitrogenium.MOD_ID)).append(", Minecraft ").append(version("minecraft"))
				.append(", Fabric Loader ").append(version("fabricloader")).append('\n');
		s.append(e.launcher().displayName()).append(", ").append(System.getProperty("os.name")).append(' ').append(e.arch()).append(", ").append(e.cpuCores()).append(" cores")
				.append(e.soc() == null || e.soc().isBlank() ? "" : " " + e.soc()).append(", RAM ").append(e.deviceRamMb()).append(" MB, heap ").append(e.heapMaxMb()).append(" MB\n");
		s.append(e.glRenderer()).append(" | ").append(e.glVersion()).append(" | ").append(e.backend().displayName()).append('\n');
		s.append("Java ").append(System.getProperty("java.version")).append(", tuning ").append(JvmTuner.status()).append('\n');
		s.append("World: ").append(DrawChoice.way()).append(DrawChoice.measured() ? " (measured)" : "").append(", ").append(Terrain.active() ? "engine " + Terrain.statistics() : "game")
				.append(", distance ").append(client.options.getEffectiveRenderDistance()).append('\n');
		s.append("Threads: ").append(dev.nitrogenium.cpu.threading.SmartThreads.state()).append('\n');
		s.append("Far world: ").append(FarWorld.distance()).append(" chunks, ").append(FarWorld.state()).append("; remembered: ").append(Far.state()).append('\n');
		if (Benchmark.farResult() != null) s.append(Benchmark.farResult());
		String[] faults = Faults.ids();
		s.append("Switched off after errors: ").append(faults.length == 0 ? "nothing" : String.join(", ", faults)).append('\n');
		s.append("Changed settings: ").append(changes()).append('\n');
		TreeSet<String> mods = new TreeSet<>();
		FabricLoader.getInstance().getAllMods().forEach(m -> {
			String id = m.getMetadata().getId();
			if (m.getContainingMod().isEmpty() && !id.equals("java") && !id.equals("minecraft")) mods.add(id + " " + m.getMetadata().getVersion().getFriendlyString());
		});
		s.append("Mods (").append(mods.size()).append("): ").append(String.join(", ", mods)).append('\n');
		List<BenchResult> h = BenchResult.history();
		if (!h.isEmpty()) s.append("\nLast benchmark:\n").append(BenchmarkScreen.text(h.get(0))).append('\n');
		String log = log();
		String name = client.getUser().getName();
		// addresses are only in the log; elsewhere four numbers are a version
		return HOME.matcher(s).replaceAll("$1<user>") + "\n--- latest.log ---\n" + clean(log, name);
	}

	/** Takes out what is nobody's business. */
	static String clean(String s, String player) {
		s = HOME.matcher(s).replaceAll("$1<user>");
		s = LONG.matcher(s).replaceAll("<key>");
		s = KEY.matcher(s).replaceAll("$1<hidden>");
		s = UUID.matcher(s).replaceAll("<id>");
		s = SERVER.matcher(s).replaceAll("$1 <server>");
		s = IP.matcher(s).replaceAll("<address>");
		return player == null || player.length() < 3 ? s : s.replace(player, "<player>");
	}

	private static String version(String id) {
		return FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	/** Settings of the mod that are not as they come, by name. */
	private static String changes() {
		Gson g = new Gson();
		List<String> out = new ArrayList<>();
		differ("", g.toJsonTree(NitrogeniumConfig.get()).getAsJsonObject(), g.toJsonTree(new NitrogeniumConfig()).getAsJsonObject(), out);
		return out.isEmpty() ? "none" : String.join(", ", out);
	}

	private static void differ(String path, JsonObject is, JsonObject was, List<String> out) {
		for (var e : is.entrySet()) {
			String k = e.getKey();
			JsonElement v = e.getValue(), w = was.get(k);
			if (k.startsWith("lastDeath") || k.startsWith("autoWay") || k.equals("lastSeen") || k.equals("lastJerk") || v.equals(w)) continue;
			if (v.isJsonObject() && w != null && w.isJsonObject()) differ(path + k + ".", v.getAsJsonObject(), w.getAsJsonObject(), out);
			else if (!v.isJsonArray() || v.toString().length() < 80) out.add(path + k + "=" + v);
		}
	}

	/** The first lines of trouble and the end. Chat stays out. */
	private static String log() {
		Path file = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("latest.log");
		try {
			byte[] all = Files.readAllBytes(file);
			String s = CHAT.matcher(new String(all, StandardCharsets.UTF_8)).replaceAll("");
			if (s.length() <= LOG) return s;
			String end = s.substring(s.length() - LOG);
			StringBuilder early = new StringBuilder();
			boolean trouble = false;
			for (String line : s.substring(0, Math.min(s.length() - LOG, 8_000_000)).split("\\R")) {
				boolean own = line.startsWith("[");
				if (own) trouble = line.contains("/ERROR]") || line.contains("[Nitrogenium]");
				if (trouble || !own && line.startsWith("Caused by")) early.append(line, 0, Math.min(line.length(), 400)).append('\n');
				if (early.length() > LINES - LOG) break;
			}
			return early + "[...]\n" + end;
		} catch (IOException | RuntimeException e) {
			return "(cannot be read: " + e.getClass().getSimpleName() + ")";
		}
	}
}
