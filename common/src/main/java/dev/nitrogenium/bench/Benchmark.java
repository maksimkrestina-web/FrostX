package dev.nitrogenium.bench;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.governor.FrameSections;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.governor.ThermalProbe;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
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
	/** Seconds of one full turn; a run measures two. */
	private static final double TURN = Double.parseDouble(System.getProperty("nitrogenium.benchTurn", "6"));
	/** Longest wait for chunks before a run is measured anyway. */
	private static final double MAX_WAIT = 30;
	/** Longest wait before the first run: right after joining, chunks keep arriving for a while. */
	private static final double MAX_FIRST_WAIT = 60;
	/** Longest wait for the server to take the player to the start of a flight. */
	private static final double ARRIVAL = 30;
	/** Since when no chunk has arrived and every section in view is built. */
	private static long quietSince;
	private static int chunksLoaded;

	/** Flying over new land instead of turning in place, see {@link Flight}. */
	private static boolean moving;
	/** The player has reached the start of the flight. */
	private static boolean arrived;
	private static StallWatch stalls;
	private static MemoryWatch memory;
	/** Added up over a run: the parts of its frames, and the marks they were measured with. */
	private static double[][] partSums;
	private static long[] marks;
	private static BenchResult.Run[] extra;
	private static double markNanos;
	/** The usual frame so far: only frames far from it are looked at closely while the game runs. */
	private static float usualNow;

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
	private static final int MOVING_CAPACITY = 32768;
	/** [run][column of {@link BenchStats}][frame]. */
	private static float[][][] table;
	private static int[] count;
	private static int lastCore;
	/** Cores the render thread may use normally, while a run keeps it on the fast ones; else null. */
	private static long[] coresBefore;
	/** Hitches looked at per benchmark, and kept in the result for each side. */
	private static final int MAX_HITCHES = 2000, KEEP_HITCHES = 20;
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
		s.add(new Step("on, vanilla chunk drawing", false, c -> {
			c.drawBackend = NitrogeniumConfig.DrawBackend.VANILLA;
			c.directionalFaceCulling = false;
		}));
		s.add(new Step("on, vanilla chunk updates", false, c -> c.budgetedChunkUploads = c.cameraPriorityRebuilds = c.alwaysDeferChunkUpdates = false));
		s.add(new Step("on, all animations", false, c -> c.animateOnlyVisible = false));
		s.add(ON);
		s.add(OFF);
		start(client, s);
	}

	/**
	 * A straight flight over land that does not exist yet: chunks are generated, sent, built and
	 * uploaded all the time, which standing still never shows. Singleplayer only; the player comes back.
	 */
	public static void startMoving(Minecraft client) {
		if (running || client.player == null || client.level == null) return;
		String no = Flight.start(client);
		if (no != null) {
			client.setScreen(null);
			Ui.overlay(client, Component.translatable(no));
			Nitrogenium.LOGGER.info("[Nitrogenium] No flight: {}", no);
			return;
		}
		moving = true;
		start(client, List.of(OFF, ON, ON, OFF));
		stalls = new StallWatch(Thread.currentThread());
		memory = new MemoryWatch();
	}

	private static void start(Minecraft client, List<Step> plan) {
		if (running || client.player == null || client.level == null) return;
		steps = plan;
		table = new float[plan.size()][BenchStats.COLUMNS][moving ? MOVING_CAPACITY : CAPACITY];
		count = new int[plan.size()];
		partSums = new double[plan.size()][FrameSections.Part.values().length];
		marks = new long[plan.size()];
		extra = new BenchResult.Run[plan.size()];
		for (int i = 0; i < extra.length; i++) extra[i] = new BenchResult.Run();
		markNanos = FrameSections.markNanos();
		usualNow = 0;
		arrived = false;
		lastCore = -1;
		PerformanceGovernor.get().restoreBaseline(client);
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
		client.setScreen(null);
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
		step.change().accept(c);
		NitrogeniumConfig.set(c);
		dev.nitrogenium.render.region.RegionRenderer.requestReload();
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
		c.directionalFaceCulling = false;
		c.leavesCulling = false;
		c.entityCulling = false;
		c.blockEntityCulling = false;
		c.blockEntityDistance = 64;
		c.particleDistance = 128;
		c.maxParticles = 16384;
		c.thinParticles = false;
		c.animateOnlyVisible = false;
		c.animateWater = c.animateLava = c.animateFire = c.animatePortal = c.animateOther = true;
		c.budgetedChunkUploads = false;
		c.cameraPriorityRebuilds = false;
		c.alwaysDeferChunkUpdates = false;
	}

	/** Start of every frame, render thread. */
	public static void onFrame(Minecraft client) {
		if (!running) return;
		var p = client.player;
		if (p == null || client.level == null || !Ui.noScreen(client)) {
			stop(client, "nitrogenium.bench.cancelled");
			return;
		}
		if (!moving && (p.hurtTime > 0 || p.distanceToSqr(x0, y0, z0) > 2.25)) {
			stop(client, "nitrogenium.bench.disturbed");
			return;
		}
		long now = System.nanoTime();
		if (moving && !arrived) {
			if (!Flight.arrived(client)) {
				if (now - phaseStart > ARRIVAL * 1e9) stop(client, "nitrogenium.bench.cancelled");
				return;
			}
			arrived = true;
			phaseStart = quietSince = now;
		}
		float ms = lastFrame == 0 ? 0 : (now - lastFrame) / 1e6f;
		long frameStart = lastFrame;
		lastFrame = now;
		long cpuNow = THREADS == null ? 0 : THREADS.getCurrentThreadCpuTime();
		float cpu = lastCpu == 0 ? -1 : (cpuNow - lastCpu) / 1e6f;
		lastCpu = cpuNow;
		double t = (now - phaseStart) / 1e9;
		int chunks = client.level.getChunkSource().getLoadedChunksCount();
		if (chunks != chunksLoaded || !ready(client)) quietSince = now;
		chunksLoaded = chunks;
		if (stalls != null) stalls.frame(measuring ? now : 0);
		boolean slow = ms > 25 && ms > 2 * usualNow;
		if (ms > 0) usualNow = usualNow == 0 ? ms : usualNow * (ms > usualNow ? 1.02f : 0.98f);
		if (measuring) {
			if (ms > 0 && count[run] < table[run][0].length) {
				record(ms, cpu);
				if (slow && HITCHES.size() < MAX_HITCHES) {
					HITCHES.add(hitch(ms, (float) t, cpu, frameStart, now));
					// writing it down must not count as part of the next frame
					lastFrame = System.nanoTime();
				}
			}
			if (t >= length()) {
				endRun(client);
				if (run + 1 == steps.size()) {
					finish(client);
					return;
				}
				beginRun(client, run + 1);
				t = 0;
			}
		} else if (moving ? hovered(client, now, t) : t >= TURN && t % TURN < 0.25 * TURN && (run == 0 ? settled(client, now, t) : ready(client) || t >= MAX_WAIT)) {
			// whole turns only, so every run is measured over the same views
			measuring = true;
			Flight.takeChunks();
			if (memory != null) memory.begin();
			phaseStart = lastFrame = System.nanoTime();
			t = 0;
		}
		if (moving) {
			Flight.place(p, run * Flight.SECONDS + (measuring ? Math.min(t, Flight.SECONDS) : 0));
			return;
		}
		double a = t / TURN;
		p.setYRot(yaw0 + (float) (360 * (a - Math.floor(a))));
		p.setXRot((float) (8 + 14 * Math.sin(2 * Math.PI * a)));
		p.yRotO = p.getYRot();
		p.xRotO = p.getXRot();
	}

	/** Seconds one run measures. */
	private static double length() {
		return moving ? Flight.SECONDS : 2 * TURN;
	}

	/** Between two stretches of the flight: the land in sight has arrived and is built. */
	private static boolean hovered(Minecraft client, long now, double t) {
		double longest = (run == 0 ? 4 : 4 / 3.0) * Flight.SECONDS, quiet = Math.max(1, Flight.SECONDS / 10);
		return t >= quiet && now - quietSince >= quiet * 1e9 && Flight.landThere(client) || t >= longest;
	}

	private static void endRun(Minecraft client) {
		if (!moving) return;
		BenchResult.Run e = extra[run];
		e.memory = memory.end();
		e.chunks = Flight.takeChunks();
		var server = client.getSingleplayerServer();
		if (server != null) e.serverTick = server.getAverageTickTimeNanos() / 1e6;
	}

	/** One row of the table for the frame that has just ended. */
	private static void record(float ms, float cpu) {
		float[][] f = table[run];
		int i = count[run]++;
		f[BenchStats.MS][i] = ms;
		f[BenchStats.GC][i] = FrameProfiler.lastGc();
		f[BenchStats.SWAP][i] = FrameProfiler.last(FrameProfiler.SWAP);
		f[BenchStats.CHUNKS][i] = FrameProfiler.last(FrameProfiler.CULL) + FrameProfiler.last(FrameProfiler.CHUNKS) + FrameProfiler.last(FrameProfiler.DRAW);
		f[BenchStats.WORLD][i] = FrameProfiler.last(FrameProfiler.WORLD);
		f[BenchStats.TICK][i] = FrameProfiler.last(FrameProfiler.TICK);
		f[BenchStats.CPU][i] = Math.max(0, cpu);
		FrameSections.addLast(partSums[run]);
		marks[run] += FrameSections.lastMarks();
		int core = dev.nitrogenium.cpu.Cores.current();
		// on a slow core at either end of the frame; -1 where cores are all alike or unknown
		f[BenchStats.SLOW_CORE][i] = core < 0 || !dev.nitrogenium.cpu.Cores.mixed() ? -1
				: dev.nitrogenium.cpu.Cores.slow(core) || dev.nitrogenium.cpu.Cores.slow(lastCore) ? 1 : 0;
		lastCore = core;
		// reading the clock opens a file: only for long frames and now and then for a usual one
		if (ms > 16 || i % 64 == 0) f[BenchStats.MHZ][i] = dev.nitrogenium.cpu.Cores.mhz(core);
	}

	/** The frame that has just ended: {@link FrameProfiler} was closed for it a moment ago. */
	private static Hitch hitch(float ms, float at, float cpu, long from, long to) {
		Hitch h = new Hitch();
		h.run = run;
		h.at = at;
		h.ms = ms;
		h.gc = FrameProfiler.lastGc();
		h.swap = FrameProfiler.last(FrameProfiler.SWAP);
		h.chunks = FrameProfiler.last(FrameProfiler.CULL) + FrameProfiler.last(FrameProfiler.CHUNKS) + FrameProfiler.last(FrameProfiler.DRAW);
		h.world = FrameProfiler.last(FrameProfiler.WORLD);
		h.tick = FrameProfiler.last(FrameProfiler.TICK);
		h.cpu = cpu;
		h.parts = FrameSections.copyLast();
		h.slowest = FrameSections.slowest(4, 3f);
		if (stalls != null) {
			h.stopped = stalls.stopped(from, to);
			h.doing = stalls.doing(from, to);
		}
		return h;
	}

	/**
	 * The first run would otherwise measure the world still loading, and as it is a run without the
	 * mod, the mod would look better than it is: a phone report had 26 hitches there and none later.
	 */
	private static boolean settled(Minecraft client, long now, double t) {
		return t >= 2 * TURN && now - quietSince >= TURN * 1e9 || t >= MAX_FIRST_WAIT;
	}

	/** All chunk sections in view are built. */
	private static boolean ready(Minecraft client) {
		return dev.nitrogenium.compat.Compat.SODIUM || client.levelRenderer.hasRenderedAllSections();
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
			BenchResult.Run s = extra[i];
			for (int j = 0; j < count[i]; j++) {
				float ms = ms(i)[j];
				if (ms > 50) s.over50++;
				if (ms > 100) s.over100++;
				s.longest = Math.max(s.longest, ms);
			}
			int frames = Math.max(1, count[i]);
			float[] average = new float[partSums[i].length];
			for (int j = 0; j < average.length; j++) average[j] = (float) (partSums[i][j] /= frames);
			if (moving) s.parts = FrameSections.describe(average, 0.05f) + String.format(java.util.Locale.ROOT, "; measuring itself %.3f ms (%d marks)", marks[i] * markNanos / frames / 1e6, marks[i] / frames);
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
		r.moving = moving;
		if (moving) r.flightSeconds = Flight.SECONDS;
		List<Hitch> hitches = new ArrayList<>();
		// one limit for all runs: judged against its own usual frame, the faster side would get the stricter limit
		float usual = (float) Math.max(r.medianOff, r.medianOn);
		for (Hitch h : HITCHES) {
			int at = -1;
			for (int i = 0; i < 4; i++) if (main[i] == h.run) at = i;
			if (at < 0 || !Hitch.is(h.ms, usual)) continue;
			h.judge(partSums[h.run]);
			h.run = at;
			hitches.add(h);
		}
		r.take(hitches, KEEP_HITCHES);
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
		if (moving) BenchmarkScreen.writeReport(r);
		restore(client);
		client.setScreen(new BenchmarkScreen(null));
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
		if (stalls != null) stalls.stop();
		if (memory != null) memory.close();
		stalls = null;
		memory = null;
		NitrogeniumConfig.set(userConfig);
		NitrogeniumConfig.holdSaving(false);
		client.options.framerateLimit().set(userLimit);
		client.options.enableVsync().set(userVsync);
		if (client.player != null) {
			client.player.setYRot(yaw0);
			client.player.setXRot(0);
		}
		if (moving) Flight.goBack(client);
		moving = false;
		dev.nitrogenium.render.region.RegionRenderer.requestReload();
	}

	private static int temperature() {
		float t = ThermalProbe.cpuTemperature();
		return Float.isNaN(t) || t <= 0 ? -1 : Math.round(t);
	}

	private static String version(String id) {
		return FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	/** Progress at the top of the screen. */
	public static void render(GuiGraphics c, Minecraft client) {
		if (!running) return;
		double t = (System.nanoTime() - phaseStart) / 1e9;
		double part = measuring ? (1 + Math.min(1, t / length()) * 2) / 3 : Math.min(1, t / (moving ? length() : TURN)) / 3;
		Component text = Component.translatable(!moving ? "nitrogenium.bench.progress" : measuring ? "nitrogenium.bench.flight.progress" : "nitrogenium.bench.flight.loading", (int) Math.round((run + part) / steps.size() * 100));
		int w = client.font.width(text) + 16, x = (c.guiWidth() - w) / 2, y = c.guiHeight() / 4;
		CryoTheme.glass(c, x, y, w, 18, 0xD80B1017, CryoTheme.BORDER_HI);
		Ui.text(c, client.font, text, x + 8, y + 5, 0xFFFFFFFF, true);
	}
}
