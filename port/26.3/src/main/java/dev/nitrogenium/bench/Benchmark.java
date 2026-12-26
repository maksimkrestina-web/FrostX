package dev.nitrogenium.bench;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.DrawWay;
import dev.nitrogenium.terrain.DrawChoice;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.governor.Pace;
import dev.nitrogenium.governor.Phases;
import dev.nitrogenium.governor.ThermalProbe;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Measures what the mod's optimizations are worth on this device, in this place.
 * <p>
 * The player stands still while the view turns the same way four times: without the optimizations,
 * with them, with them, without them. That order cancels slow drift (a phone that heats up and
 * throttles would otherwise make whatever is measured last look bad), and the two runs of each kind
 * show how far the numbers scatter by themselves. Every run starts with a full unmeasured turn, so
 * chunks rebuilt for the other setting are done first.
 * <p>
 * "Without" switches off everything the mod can switch while the game runs. The mod's hooks stay in
 * the game, so a game without the jar may be a little faster than that. Built-in shaders and the
 * governor are off on both sides; resolution scale and video settings are the player's own on both.
 * The detailed benchmark puts more runs between the two halves, each with one part of the mod switched
 * off (or the render thread kept on fast cores), to show which part a slow frame comes from.
 * The player's settings come back when the benchmark ends, however it ends, and are never written
 * to disk in between.
 */
public final class Benchmark {
	/** One run: its name in the report and how it differs from the player's settings with the mod on. */
	private record Step(String name, boolean fastCores, java.util.function.Consumer<NitrogeniumConfig> change) {
	}

	private static final Step OFF = new Step("off", false, Benchmark::switchOff), ON = new Step("on", false, c -> {
	});
	private static List<Step> steps = List.of(OFF, ON, ON, OFF);
	/** Runs that only find out who draws the world fastest: the ways, each in the order of the runs. */
	private static List<DrawWay> ways;
	/** Seconds of one full turn; a run measures two. */
	private static final double TURN = Double.parseDouble(System.getProperty("nitrogenium.benchTurn", "6"));
	/** The same for the runs that go on now. */
	private static double turn = TURN;
	/** Longest wait for chunks before a run is measured anyway. */
	private static final double MAX_WAIT = 30;
	/** Longest wait before the first run: right after joining, chunks keep arriving for a while. */
	private static final double MAX_FIRST_WAIT = 60;
	/** Since when no chunk has arrived and every section in view is built. */
	private static long quietSince;
	private static int chunksLoaded;

	private static boolean running;
	private static int run;
	private static boolean measuring;
	private static long phaseStart, lastFrame;
	private static float yaw0;
	private static double x0, y0, z0;
	private static NitrogeniumConfig userConfig;
	private static int userLimit;
	private static boolean userVsync;
	/** Frames kept per run: 12 s at 1300 FPS. Allocated for the time of a benchmark only. */
	private static final int CAPACITY = 16384;
	/** [run][column of {@link BenchStats}][frame]. */
	private static float[][][] table;
	private static int[] count;
	private static int lastCore;
	/** Cores the render thread may use normally, while a run keeps it on the fast ones; else null. */
	private static long[] coresBefore;
	private static final int MAX_HITCHES = 40;
	private static final java.util.ArrayList<Hitch> HITCHES = new java.util.ArrayList<>();
	private static final java.lang.management.ThreadMXBean THREADS = threads();
	private static long lastCpu;
	private static int tempBefore;
	private static BenchResult last;

	private Benchmark() {
	}

	private static java.lang.management.ThreadMXBean threads() {
		try {
			var b = java.lang.management.ManagementFactory.getThreadMXBean();
			return b.isCurrentThreadCpuTimeSupported() && b.isThreadCpuTimeEnabled() ? b : null;
		} catch (Throwable t) {
			return null; // some Android runtimes come without it
		}
	}

	public static boolean running() {
		return running;
	}

	/** Result of the last benchmark of this session, or null. */
	public static BenchResult last() {
		return last;
	}

	public static void start(Minecraft client) {
		start(client, List.of(OFF, ON, ON, OFF));
	}

	/** About three minutes: also every part of the mod by itself. */
	public static void startDetailed(Minecraft client) {
		List<Step> s = new ArrayList<>(List.of(OFF, ON));
		if (dev.nitrogenium.cpu.Cores.mixed()) s.add(new Step("on, fast cores only", true, c -> {
		}));
		s.add(new Step("on, no object culling", false, c -> c.entityCulling = c.blockEntityCulling = false));
		s.add(new Step("on, vanilla chunk drawing", false, c -> c.drawBackend = NitrogeniumConfig.DrawBackend.VANILLA));
		for (DrawWay w : List.of(DrawWay.ALL, DrawWay.REGIONS, DrawWay.SINGLE)) {
			if (w != DrawChoice.way() && (w != DrawWay.ALL || !EnvironmentDetector.get().android())) s.add(new Step("on, " + name(w), false, c -> draw(c, w)));
		}
		s.add(new Step("on, all animations", false, c -> c.animateOnlyVisible = false));
		s.add(ON);
		s.add(OFF);
		start(client, s);
	}

	private static String name(DrawWay w) {
		return switch (w) {
			case ALL -> "engine, all blocks at once";
			case REGIONS -> "engine, one draw call per region";
			case SINGLE -> "engine, single draw calls";
			case GAME -> "vanilla chunk drawing";
		};
	}

	private static void draw(NitrogeniumConfig c, DrawWay w) {
		c.drawBackend = NitrogeniumConfig.DrawBackend.AUTO;
		c.autoWay = w;
		c.autoWayFor = DrawChoice.device();
	}

	/** About a minute: the game's own world renderer against the engine, there and back so that heat hurts both alike. */
	public static void startChoice(Minecraft client) {
		if (running || !dev.nitrogenium.compat.Compat.ownTerrain()) return;
		DrawWay engine = DrawChoice.engine();
		List<DrawWay> plan = List.of(DrawWay.GAME, engine, DrawWay.REGIONS, engine, DrawWay.GAME);
		List<Step> s = new ArrayList<>();
		for (DrawWay w : plan) s.add(new Step(name(w), false, c -> draw(c, w)));
		start(client, s, plan);
	}

	/** Chunks of the game and of the far world, in the order of the runs; null for the other benchmarks. */
	private static int[][] reaches;
	private static int userDistance;
	private static String farResult;

	/** About two and a half minutes: what the far world costs, against more chunks of the game; there and back. */
	public static void startFar(Minecraft client) {
		if (running || client.player == null) return;
		String why = dev.nitrogenium.far.FarWorld.obstacle();
		if (why != null) {
			Ui.chat(client, Component.translatable(why));
			return;
		}
		int near = EnvironmentDetector.get().android() ? 8 : 12;
		int[] a = {near, 0}, b = {near, 32}, c = {near, 64}, d = {near * 2, 0};
		int[][] plan = {a, b, c, d, d, c, b, a};
		List<Step> s = new ArrayList<>();
		Step last = null;
		for (int i = 0; i < plan.length; i++) {
			int[] p = plan[i];
			if (i == 0 || plan[i - 1] != p) last = new Step(farName(p), false, x -> {
				x.farDistance = p[1];
				client.options.renderDistance().set(p[0]);
			});
			s.add(last);
		}
		start(client, s, null);
		if (running) {
			reaches = plan;
			turn = TURN * 2 / 3;
		}
	}

	private static String farName(int[] p) {
		return p[1] == 0 ? Integer.toString(p[0]) : p[0] + "+" + p[1];
	}

	/** The last result of {@link #startFar}, or null. */
	public static String farResult() {
		return farResult;
	}

	private static void finishFar(Minecraft client) {
		int[][] plan = reaches;
		StringBuilder line = new StringBuilder(), text = new StringBuilder("Nitrogenium ").append(version(Nitrogenium.MOD_ID)).append(", far world\n");
		var env = EnvironmentDetector.get();
		text.append(env.gpuLabel()).append(", ").append(env.launcher().displayName()).append(", ").append(env.backend().displayName()).append(", Minecraft ").append(version("minecraft")).append(", ")
				.append(client.getWindow().getWidth()).append('x').append(client.getWindow().getHeight()).append(" \u00d7").append(Math.round(userConfig.renderScale * 100)).append("%, ")
				.append(userConfig.farDetail).append(", plants ").append(userConfig.farPlants).append(", drawn by ").append(DrawChoice.way()).append('\n');
		text.append(String.format(java.util.Locale.ROOT, "land known within 32 chunks %.0f %%, within 64 %.0f %%\n", dev.nitrogenium.far.FarWorld.known(32) * 100, dev.nitrogenium.far.FarWorld.known(64) * 100));
		for (int i = 0; i < plan.length / 2; i++) {
			int j = plan.length - 1 - i;
			double x = BenchStats.fps(ms(i), count[i]), y = BenchStats.fps(ms(j), count[j]), low = (BenchStats.low1(ms(i), count[i]) + BenchStats.low1(ms(j), count[j])) / 2;
			line.append(i == 0 ? "" : ", ").append(farName(plan[i])).append(": ").append(Math.round((x + y) / 2));
			text.append(String.format(java.util.Locale.ROOT, "%s chunks: %.1f fps (%.1f, %.1f), 1%% low %.1f, %s\n", farName(plan[i]), (x + y) / 2, x, y, low, FAR_STATES[i] == null ? "" : FAR_STATES[i]));
		}
		farResult = text.toString();
		for (String l : farResult.split("\n")) Nitrogenium.LOGGER.info("[Nitrogenium] {}", l);
		restore(client);
		client.keyboardHandler.setClipboard(farResult);
		Ui.chat(client, Component.translatable("nitrogenium.far.result", line.toString()));
		Component egg = dev.nitrogenium.egg.Eggs.bench(BenchStats.fps(ms(0), count[0]));
		if (egg != null) Ui.chat(client, egg);
	}

	private static final String[] FAR_STATES = new String[8];

	private static void start(Minecraft client, List<Step> plan) {
		start(client, plan, null);
	}

	private static void start(Minecraft client, List<Step> plan, List<DrawWay> choice) {
		if (running || client.player == null || client.level == null) return;
		ways = choice;
		reaches = null;
		userDistance = client.options.renderDistance().get();
		turn = choice == null ? TURN : TURN * 0.6;
		steps = plan;
		table = new float[plan.size()][BenchStats.COLUMNS][CAPACITY];
		count = new int[plan.size()];
		lastCore = -1;
		Pace.reset();
		userConfig = NitrogeniumConfig.get();
		userLimit = client.options.framerateLimit().get();
		userVsync = client.options.enableVsync().get();
		NitrogeniumConfig.save();
		NitrogeniumConfig.holdSaving(true);
		client.options.framerateLimit().set(260);
		client.options.enableVsync().set(false);
		yaw0 = client.player.getYRot();
		x0 = client.player.getX();
		y0 = client.player.getY();
		z0 = client.player.getZ();
		tempBefore = temperature();
		HITCHES.clear();
		lastCpu = 0;
		running = true;
		lastFrame = 0;
		client.gui.setScreen(null);
		beginRun(client, 0);
		Nitrogenium.LOGGER.info("[Nitrogenium] Benchmark started");
	}

	private static void beginRun(Minecraft client, int r) {
		run = r;
		measuring = false;
		phaseStart = System.nanoTime();
		Step step = steps.get(r);
		keepOnFastCores(step.fastCores());
		if (r > 0 && steps.get(r - 1) == step) return; // the same settings as the run before
		NitrogeniumConfig c = userConfig.copy();
		c.shaders.enabled = false;
		c.governorEnabled = false;
		c.dynamicResolution = false;
		c.backgroundFpsLimit = 0;
		c.farDistance = 0; // more to see, not a faster game: it is measured by itself
		step.change().accept(c);
		NitrogeniumConfig.set(c);
		dev.nitrogenium.terrain.Terrain.requestReload();
	}

	private static void keepOnFastCores(boolean on) {
		if (on && coresBefore == null) coresBefore = dev.nitrogenium.cpu.Cores.stayOnFast();
		else if (!on && coresBefore != null) {
			dev.nitrogenium.cpu.Cores.setAffinity(coresBefore);
			coresBefore = null;
		}
	}

	/** Everything that can be switched off while the game runs, back to what vanilla does. */
	static void switchOff(NitrogeniumConfig c) {
		c.drawBackend = NitrogeniumConfig.DrawBackend.VANILLA;
		c.leavesCulling = false;
		c.entityCulling = false;
		c.blockEntityCulling = false;
		c.blockEntityDistance = 64;
		c.particleDistance = 128;
		c.maxParticles = 16384;
		c.thinParticles = false;
		c.animateOnlyVisible = false;
		c.animateWater = c.animateLava = c.animateFire = c.animatePortal = c.animateOther = true;
	}

	/** Start of every frame, render thread. */
	public static void onFrame(Minecraft client) {
		if (!running) return;
		var p = client.player;
		if (p == null || client.level == null || !Ui.noScreen(client)) {
			stop(client, "nitrogenium.bench.cancelled");
			return;
		}
		if (p.hurtTime > 0 || p.distanceToSqr(x0, y0, z0) > 2.25) {
			stop(client, "nitrogenium.bench.disturbed");
			return;
		}
		long now = System.nanoTime();
		float ms = lastFrame == 0 ? 0 : (now - lastFrame) / 1e6f;
		lastFrame = now;
		long cpuNow = THREADS == null ? 0 : THREADS.getCurrentThreadCpuTime();
		float cpu = lastCpu == 0 ? -1 : (cpuNow - lastCpu) / 1e6f;
		lastCpu = cpuNow;
		double t = (now - phaseStart) / 1e9;
		int chunks = client.level.getChunkSource().getLoadedChunksCount();
		if (chunks != chunksLoaded || !ready(client)) quietSince = now;
		chunksLoaded = chunks;
		if (measuring) {
			if (ms > 0 && count[run] < CAPACITY) {
				record(ms, cpu);
				if (ms > 25 && HITCHES.size() < MAX_HITCHES * steps.size()) HITCHES.add(hitch(ms, (float) t, cpu));
			}
			if (t >= turns() * turn) {
				if (run + 1 == steps.size()) {
					if (reaches != null) finishFar(client);
					else if (ways != null) choose(client);
					else finish(client);
					return;
				}
				beginRun(client, run + 1);
				if (reaches != null) quietSince = now;
				t = 0;
			}
		} else if (t >= turn && t % turn < 0.25 * turn && (run == 0 || reaches != null ? settled(client, now, t) : ready(client) || t >= MAX_WAIT)) {
			// whole turns only, so every run is measured over the same views
			measuring = true;
			if (reaches != null) FAR_STATES[run] = dev.nitrogenium.far.FarWorld.state();
			phaseStart = now;
			t = 0;
		}
		double a = t / turn;
		p.setYRot(yaw0 + (float) (360 * (a - Math.floor(a))));
		p.setXRot((float) (8 + 14 * Math.sin(2 * Math.PI * a)));
		p.yRotO = p.getYRot();
		p.xRotO = p.getXRot();
	}

	/** One row of the table for the frame that has just ended. */
	private static void record(float ms, float cpu) {
		float[][] f = table[run];
		int i = count[run]++;
		f[BenchStats.MS][i] = ms;
		f[BenchStats.GC][i] = Phases.gc();
		f[BenchStats.SWAP][i] = Phases.last(Phases.SWAP);
		f[BenchStats.CHUNKS][i] = Phases.last(Phases.CHUNKS) + Phases.last(Phases.DRAW);
		f[BenchStats.WORLD][i] = Phases.last(Phases.WORLD);
		f[BenchStats.TICK][i] = Phases.last(Phases.TICK);
		f[BenchStats.CPU][i] = Math.max(0, cpu);
		int core = dev.nitrogenium.cpu.Cores.current();
		// on a slow core at either end of the frame; -1 where cores are all alike or unknown
		f[BenchStats.SLOW_CORE][i] = core < 0 || !dev.nitrogenium.cpu.Cores.mixed() ? -1
				: dev.nitrogenium.cpu.Cores.slow(core) || dev.nitrogenium.cpu.Cores.slow(lastCore) ? 1 : 0;
		lastCore = core;
		// reading the clock opens a file: only for long frames and now and then for a usual one
		if (ms > 16 || i % 64 == 0) f[BenchStats.MHZ][i] = dev.nitrogenium.cpu.Cores.mhz(core);
	}

	/** The frame that has just ended: {@link Phases} was closed for it a moment ago. */
	private static Hitch hitch(float ms, float at, float cpu) {
		Hitch h = new Hitch();
		h.run = run;
		h.at = at;
		h.ms = ms;
		h.gc = Phases.gc();
		h.swap = Phases.last(Phases.SWAP);
		h.chunks = Phases.last(Phases.CHUNKS) + Phases.last(Phases.DRAW);
		h.world = Phases.last(Phases.WORLD);
		h.tick = Phases.last(Phases.TICK);
		h.cpu = cpu;
		return h;
	}

	/**
	 * The first run would otherwise measure the world still loading, and as it is a run without the
	 * mod, the mod would look better than it is: a phone report had 26 hitches there and none later.
	 */
	private static boolean settled(Minecraft client, long now, double t) {
		return t >= 2 * turn && now - quietSince >= turn * 1e9 || t >= MAX_FIRST_WAIT;
	}

	/** All chunk sections in view are built. */
	private static boolean ready(Minecraft client) {
		return (dev.nitrogenium.compat.Compat.SODIUM || client.levelRenderer.hasRenderedAllSections()) && (reaches == null || dev.nitrogenium.far.FarWorld.settled());
	}

	private static int turns() {
		return ways == null ? 2 : 1;
	}

	/** Keeps the fastest way for this device and says so. */
	private static void choose(Minecraft client) {
		DrawWay best = null;
		double most = 0, game = 0, engine = 0;
		StringBuilder all = new StringBuilder();
		for (DrawWay w : new java.util.LinkedHashSet<>(ways)) {
			double sum = 0;
			int n = 0;
			for (int i = 0; i < ways.size(); i++) {
				if (ways.get(i) != w) continue;
				sum += BenchStats.fps(ms(i), count[i]);
				n++;
			}
			double fps = sum / n;
			all.append(all.isEmpty() ? "" : ", ").append(w).append(' ').append(Math.round(fps));
			if (w == DrawWay.GAME) game = fps;
			else engine = Math.max(engine, fps);
			// a few percent are chance: then what is known to work on such devices stays
			double fair = fps * (w == ways.get(EnvironmentDetector.get().android() ? 0 : 1) ? 1.03 : 1);
			if (fair > most) {
				most = fair;
				best = w;
			}
		}
		draw(userConfig, best);
		Nitrogenium.LOGGER.info("[Nitrogenium] World drawn by {}: {} fps on {}", best, all, DrawChoice.device());
		restore(client);
		NitrogeniumConfig.save();
		Ui.chat(client, Component.translatable(best == DrawWay.GAME ? "nitrogenium.choice.game" : "nitrogenium.choice.engine", Math.round(engine), Math.round(game)));
	}

	private static void finish(Minecraft client) {
		BenchResult r = new BenchResult();
		int n = steps.size();
		// off, on, ..., on, off: the outer runs are compared, whatever stands between them
		int[] main = {0, 1, n - 2, n - 1};
		r.lows = new double[4];
		r.p99s = new double[4];
		double[] swap = new double[4];
		for (int i = 0; i < 4; i++) {
			r.runs[i] = BenchStats.fps(ms(main[i]), count[main[i]]);
			r.lows[i] = BenchStats.low1(ms(main[i]), count[main[i]]);
			r.p99s[i] = BenchStats.p99(ms(main[i]), count[main[i]]);
			for (int j = 0; j < count[main[i]]; j++) swap[i] += table[main[i]][BenchStats.SWAP][j];
		}
		r.steps = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			BenchResult.Run s = new BenchResult.Run();
			s.name = steps.get(i).name();
			s.fps = BenchStats.fps(ms(i), count[i]);
			s.p99 = BenchStats.p99(ms(i), count[i]);
			s.low = BenchStats.low1(ms(i), count[i]);
			double[][] tail = BenchStats.tail(table[i], count[i]);
			s.usual = BenchStats.describe(tail[0]);
			s.slow = BenchStats.describe(tail[1]);
			r.steps.add(s);
		}
		r.fpsOff = (r.runs[0] + r.runs[3]) / 2;
		r.fpsOn = (r.runs[1] + r.runs[2]) / 2;
		r.lowOff = (r.lows[0] + r.lows[3]) / 2;
		r.lowOn = (r.lows[1] + r.lows[2]) / 2;
		r.p99Off = both(0, n - 1, BenchStats::p99);
		r.p99On = both(1, n - 2, BenchStats::p99);
		r.medianOff = both(0, n - 1, BenchStats::median);
		r.medianOn = both(1, n - 2, BenchStats::median);
		r.hitches = new ArrayList<>();
		// one limit for all runs: judged against its own usual frame, the faster side would get the stricter limit
		float usual = (float) Math.max(r.medianOff, r.medianOn);
		for (Hitch h : HITCHES) {
			int at = -1;
			for (int i = 0; i < 4; i++) if (main[i] == h.run) at = i;
			if (at < 0 || !Hitch.is(h.ms, usual) || r.hitches.size() >= MAX_HITCHES) continue;
			h.run = at;
			r.hitches.add(h);
		}
		r.workOff = 1000 / r.fpsOff - (swap[0] + swap[3]) / Math.max(1, count[0] + count[n - 1]);
		r.workOn = 1000 / r.fpsOn - (swap[1] + swap[2]) / Math.max(1, count[1] + count[n - 2]);
		var env = EnvironmentDetector.get();
		r.date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"));
		r.minecraft = version("minecraft");
		r.mod = version(Nitrogenium.MOD_ID);
		r.device = env.gpuLabel();
		r.renderer = env.launcher().displayName() + ", " + env.backend().displayName();
		r.screen = client.getWindow().getWidth() + "x" + client.getWindow().getHeight() + " \u00d7" + Math.round(userConfig.renderScale * 100) + "%";
		r.sodium = dev.nitrogenium.compat.Compat.SODIUM;
		r.renderDistance = client.options.getEffectiveRenderDistance();
		r.tempBefore = tempBefore;
		r.tempAfter = temperature();
		r.faults = String.join(", ", dev.nitrogenium.core.Faults.ids());
		last = r;
		BenchResult.add(r);
		Nitrogenium.LOGGER.info(String.format(java.util.Locale.ROOT, "[Nitrogenium] Benchmark: %.1f -> %.1f fps (%+.0f %%, runs %.1f %.1f %.1f %.1f), 1%% low %.1f -> %.1f, %s",
				r.fpsOff, r.fpsOn, r.change(), r.runs[0], r.runs[1], r.runs[2], r.runs[3], r.lowOff, r.lowOn, r.verdict()));
		for (Hitch h : r.hitches) Nitrogenium.LOGGER.info("[Nitrogenium] Benchmark hitch: {}", h);
		for (BenchResult.Run s : r.steps) Nitrogenium.LOGGER.info("[Nitrogenium] Benchmark {}", s);
		restore(client);
		client.gui.setScreen(new BenchmarkScreen(null));
	}

	private static float[] ms(int run) {
		return table[run][BenchStats.MS];
	}

	private interface Stat {
		double of(float[] ms, int n);
	}

	private static double both(int a, int b, Stat s) {
		return (s.of(ms(a), count[a]) + s.of(ms(b), count[b])) / 2;
	}

	private static void stop(Minecraft client, String message) {
		restore(client);
		Ui.overlay(client, Component.translatable(message));
		Nitrogenium.LOGGER.info("[Nitrogenium] Benchmark stopped ({})", message);
	}

	/** The player's own settings again. */
	private static void restore(Minecraft client) {
		running = false;
		keepOnFastCores(false);
		table = null;
		NitrogeniumConfig.set(userConfig);
		NitrogeniumConfig.holdSaving(false);
		client.options.framerateLimit().set(userLimit);
		client.options.enableVsync().set(userVsync);
		if (reaches != null) client.options.renderDistance().set(userDistance);
		if (client.player != null) {
			client.player.setYRot(yaw0);
			client.player.setXRot(0);
		}
		dev.nitrogenium.terrain.Terrain.requestReload();
	}

	private static int temperature() {
		float t = ThermalProbe.cpuTemperature();
		return Float.isNaN(t) || t <= 0 ? -1 : Math.round(t);
	}

	private static String version(String id) {
		return FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	/** Progress at the top of the screen. */
	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (!running) return;
		double t = (System.nanoTime() - phaseStart) / 1e9;
		double part = measuring ? (1 + Math.min(1, t / (turns() * turn)) * 2) / 3 : Math.min(1, t / turn) / 3;
		Component text = Component.translatable(ways == null ? "nitrogenium.bench.progress" : "nitrogenium.choice.progress", (int) Math.round((run + part) / steps.size() * 100));
		int w = client.font.width(text) + 16, x = (c.guiWidth() - w) / 2, y = c.guiHeight() / 4;
		CryoTheme.glass(c, x, y, w, 18, 0xD80B1017, CryoTheme.BORDER_HI);
		Ui.text(c, client.font, text, x + 8, y + 5, 0xFFFFFFFF, true);
	}
}
