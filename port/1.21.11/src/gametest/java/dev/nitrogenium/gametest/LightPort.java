package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** What the picture's thread does in the frames that take long while new land comes. No harness. */
public class LightPort implements ClientModInitializer {
	private static final String[] NAMES = {"game, far off", "game, far on", "engine, far off", "engine, far on"};
	private static final int RD = Integer.getInteger("jerk.rd", 8);
	private static final double SPEED = 14, SECONDS = 30;
	private int phase, run = -1, wait;
	private long began, gc0, cpu0;
	private Map<String, Long> threads0;
	private static volatile boolean sampling;
	private static Thread render;
	private static java.lang.reflect.Field lastField;

	private static final class Node {
		final Map<String, Node> kids = new HashMap<>();
		int n;
	}

	private static final class Trace {
		final List<Float> frames = new ArrayList<>();
		final Node slow = new Node(), usual = new Node();
		int slowSamples, usualSamples;
	}

	private static volatile Trace trace;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private static void sampler() {
		long frame = 0;
		List<StackTraceElement[]> of = new ArrayList<>();
		while (true) {
			try {
				Thread.sleep(1);
				Trace t = trace;
				if (!sampling || t == null) {
					frame = 0;
					of.clear();
					continue;
				}
				long f = lastField.getLong(null);
				if (f != frame) {
					if (frame != 0) {
						float ms = (f - frame) / 1e6f;
						t.frames.add(ms);
						boolean slow = ms > 25;
						for (StackTraceElement[] s : of) add(slow ? t.slow : t.usual, s);
						if (slow) t.slowSamples += of.size();
						else t.usualSamples += of.size();
					}
					frame = f;
					of.clear();
				}
				of.add(render.getStackTrace());
			} catch (Throwable e) {
				say("sampler %s", e);
				return;
			}
		}
	}

	private static void add(Node root, StackTraceElement[] s) {
		int from = s.length - 1;
		while (from >= 0 && !s[from].getMethodName().equals("runTick")) from--;
		Node n = root;
		n.n++;
		String before = "";
		for (int i = from - 1, depth = 0; i >= 0 && depth < 14; i--) {
			String c = s[i].getClassName();
			if (c.startsWith("java.") && !c.contains("concurrent") || c.contains("$$Lambda")) continue;
			c = c.substring(c.lastIndexOf('.') + 1);
			String m = s[i].getMethodName();
			if (m.startsWith("lambda$") || m.startsWith("wrapOperation") || m.startsWith("mixinextras$")) continue;
			String k = c + "." + m;
			if (k.equals(before)) continue;
			before = k;
			n = n.kids.computeIfAbsent(k, x -> new Node());
			n.n++;
			depth++;
		}
	}

	private static void print(Node n, int all, String in, float least, int[] lines) {
		n.kids.entrySet().stream().sorted((a, b) -> b.getValue().n - a.getValue().n).forEach(e -> {
			double share = 100.0 * e.getValue().n / Math.max(1, all);
			if (share < least || lines[0]-- <= 0) return;
			// a chain without branches on one line
			StringBuilder name = new StringBuilder(e.getKey());
			Node k = e.getValue();
			while (k.kids.size() >= 1) {
				var top = k.kids.entrySet().stream().max(Comparator.comparingInt(x -> x.getValue().n)).get();
				if (top.getValue().n < k.n * 0.93) break;
				name.append(" > ").append(top.getKey());
				k = top.getValue();
			}
			say("%s%4.1f%% %s", in, share, name);
			print(k, all, in + "  ", least, lines);
		});
	}

	private static void command(Minecraft c, String s) {
		var server = c.getSingleplayerServer();
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), s));
	}

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(c -> {
			try {
				tick(c);
			} catch (Throwable t) {
				t.printStackTrace();
				say("FAILED %s", t);
				say("end");
				Runtime.getRuntime().halt(1);
			}
		});
	}

	private static double there(Minecraft c, double x, double z) {
		int cx = (int) Math.floor(x) >> 4, cz = (int) Math.floor(z) >> 4, all = 0, have = 0;
		for (int j = -RD; j <= RD; j++) for (int i = -RD; i <= RD; i++) {
			if (i * i + j * j > RD * RD) continue;
			all++;
			if (c.level.getChunkSource().hasChunk(cx + i, cz + j)) have++;
		}
		return 100.0 * have / all;
	}

	private static long gc() {
		return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b -> b.getCollectionTime()).sum();
	}

	private static Map<String, Long> threads() {
		var b = ManagementFactory.getThreadMXBean();
		Map<String, Long> m = new HashMap<>();
		for (ThreadInfo i : b.getThreadInfo(b.getAllThreadIds())) {
			if (i == null) continue;
			String n = i.getThreadName().replaceAll("[0-9]+", "#");
			m.merge(n, Math.max(0, b.getThreadCpuTime(i.getThreadId())), Long::sum);
		}
		return m;
	}

	private static int nice() {
		try {
			return (int) Class.forName("dev.nitrogenium.cpu.threading.Nice").getMethod("count").invoke(null);
		} catch (Throwable t) {
			return -1;
		}
	}

	private static String far() {
		return dev.nitrogenium.far.FarWorld.state() + "; " + dev.nitrogenium.far.Far.state();
	}

	private void tick(Minecraft c) throws Exception {
		if (phase == 0 && c.getOverlay() == null && c.screen != null && c.level == null) {
			phase = 1;
			render = Thread.currentThread();
			lastField = Class.forName("dev.nitrogenium.governor.Frames").getDeclaredField("last");
			lastField.setAccessible(true);
			Thread s = new Thread(LightPort::sampler, "sampler");
			s.setDaemon(true);
			s.setPriority(10);
			s.start();
			c.options.renderDistance().set(RD);
			c.options.simulationDistance().set(5);
			c.options.enableVsync().set(false);
			c.options.framerateLimit().set(60);
			c.options.pauseOnLostFocus = false;
			c.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
			c.getWindow().setWindowed(320, 240);
			NitrogeniumConfig n = NitrogeniumConfig.get();
			n.governorEnabled = false;
			n.easterEggs = false;
			n.minimap = true;
			n.minimap3d = true;
			c.createWorldOpenFlows().createFreshLevel("free", new LevelSettings("free", GameType.SPECTATOR, false, Difficulty.PEACEFUL, true, new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures()), WorldDataConfiguration.DEFAULT),
					new WorldOptions(4242L, true, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
			return;
		}
		if (c.level == null || c.player == null || c.getSingleplayerServer() == null) return;
		if (c.screen != null) c.setScreen(null);
		if (phase == 1) {
			if (++wait < 200) return;
			say("cores %d, order of %d threads", Runtime.getRuntime().availableProcessors(), nice());
			phase = 2;
		}
		double at = (System.nanoTime() - began) / 1e9;
		if (phase == 2) {
			if (++run >= 4) {
				say("end");
				System.out.flush();
				phase = 9;
				Runtime.getRuntime().halt(0);
			}
			NitrogeniumConfig n = NitrogeniumConfig.get();
			boolean far = (run & 1) == 1;
			FarProfile.MAXIMUM.apply(n);
			if (!far) n.farDistance = 0;
			n.rememberWorld = far;
			n.drawBackend = run < 2 ? NitrogeniumConfig.DrawBackend.VANILLA : NitrogeniumConfig.DrawBackend.AUTO;
			n.autoWay = NitrogeniumConfig.DrawWay.SINGLE;
			n.autoWayFor = dev.nitrogenium.terrain.DrawChoice.device();
			c.levelRenderer.allChanged();
			command(c, "execute as @a in overworld run tp @s " + (20000 + run * 3000) + " 140 -8000 -90 15");
			began = System.nanoTime();
			phase = 4;
			return;
		}
		if (phase == 4 && (there(c, 20000 + run * 3000, -8000) >= 99 && at > 12 || at > 70)) {
			phase = 5;
			began = System.nanoTime();
			gc0 = gc();
			threads0 = threads();
			cpu0 = System.nanoTime();
			trace = new Trace();
			sampling = true;
			return;
		}
		if (phase == 5) {
			command(c, "tp @a " + String.format(Locale.ROOT, "%.2f", 20000 + run * 3000 + at * SPEED) + " 140 -8000 -90 15");
			if (at > SECONDS) {
				sampling = false;
				Trace t = trace;
				double secs = (System.nanoTime() - cpu0) / 1e9;
				float[] f = new float[t.frames.size()];
				for (int i = 0; i < f.length; i++) f[i] = t.frames.get(i);
				Arrays.sort(f);
				int o25 = 0, o33 = 0, o50 = 0;
				double lost = 0;
				for (float x : f) {
					if (x > 25) o25++;
					if (x > 33.4) o33++;
					if (x > 50) o50++;
					if (x > 25) lost += x - 16.7;
				}
				say("== %s: %d frames, p50 %.1f p95 %.1f p99 %.1f max %.1f; >25ms %d, >33ms %d, >50ms %d, lost %.0f ms/s; gc %.1f ms/s; there %.0f %%", NAMES[run], f.length, f[f.length / 2], f[(int) (f.length * 0.95)], f[(int) (f.length * 0.99)],
						f[f.length - 1], o25, o33, o50, lost / secs, (gc() - gc0) / secs, there(c, 20000 + run * 3000 + at * SPEED, -8000));
				Map<String, Long> th = threads();
				StringBuilder b = new StringBuilder();
				th.entrySet().stream().map(e -> Map.entry(e.getKey(), e.getValue() - threads0.getOrDefault(e.getKey(), 0L))).sorted((x, y) -> Long.compare(y.getValue(), x.getValue())).limit(14)
						.forEach(e -> b.append(String.format(Locale.ROOT, "%s %.0f%%, ", e.getKey(), e.getValue() / 1e7 / secs)));
				say("threads: %s", b);
				say("far: %s", far());
				say("-- slow frames (%d samples)", t.slowSamples);
				print(t.slow, t.slowSamples, "", 2.5f, new int[]{45});
				say("-- usual frames (%d samples)", t.usualSamples);
				print(t.usual, t.usualSamples, "", 4f, new int[]{14});
				phase = 2;
			}
		}
	}
}
