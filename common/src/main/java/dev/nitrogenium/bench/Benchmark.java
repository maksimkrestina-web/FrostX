package dev.nitrogenium.bench;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.governor.ThermalProbe;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
 * The player's settings come back when the benchmark ends, however it ends, and are never written
 * to disk in between.
 */
public final class Benchmark {
	private static final int RUNS = 4;
	/** Seconds of one full turn; a run measures two. */
	private static final double TURN = Double.parseDouble(System.getProperty("nitrogenium.benchTurn", "6"));
	/** Longest wait for chunks before a run is measured anyway. */
	private static final double MAX_WAIT = 30;

	private static boolean running;
	private static int run;
	private static boolean measuring;
	private static long phaseStart, lastFrame;
	private static float yaw0;
	private static double x0, y0, z0;
	private static NitrogeniumConfig userConfig;
	private static int userLimit;
	private static boolean userVsync;
	private static final float[][] MS = new float[RUNS][65536];
	private static final int[] N = new int[RUNS];
	private static final double[] SWAP = new double[RUNS];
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

	private static boolean withMod(int run) {
		return run == 1 || run == 2;
	}

	public static void start(Minecraft client) {
		if (running || client.player == null || client.level == null) return;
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
		java.util.Arrays.fill(N, 0);
		java.util.Arrays.fill(SWAP, 0);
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
		if (r == 2) return; // the same settings as the run before
		NitrogeniumConfig c = userConfig.copy();
		c.shaders.enabled = false;
		c.governorEnabled = false;
		c.dynamicResolution = false;
		c.backgroundFpsLimit = 0;
		if (!withMod(r)) switchOff(c);
		NitrogeniumConfig.set(c);
		dev.nitrogenium.render.region.RegionRenderer.requestReload();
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
		if (measuring) {
			if (ms > 0 && N[run] < MS[run].length) {
				MS[run][N[run]++] = ms;
				SWAP[run] += FrameProfiler.last(FrameProfiler.SWAP);
				if (ms > 25 && HITCHES.size() < MAX_HITCHES * RUNS) HITCHES.add(hitch(ms, (float) t, cpu));
			}
			if (t >= 2 * TURN) {
				if (run + 1 == RUNS) {
					finish(client);
					return;
				}
				beginRun(client, run + 1);
				t = 0;
			}
		} else if (t >= TURN && t % TURN < 0.25 * TURN && (ready(client) || t >= MAX_WAIT)) {
			// whole turns only, so every run is measured over the same views
			measuring = true;
			phaseStart = now;
			t = 0;
		}
		double a = t / TURN;
		p.setYRot(yaw0 + (float) (360 * (a - Math.floor(a))));
		p.setXRot((float) (8 + 14 * Math.sin(2 * Math.PI * a)));
		p.yRotO = p.getYRot();
		p.xRotO = p.getXRot();
	}

	/** The frame that has just ended: {@link FrameProfiler} was closed for it a moment ago. */
	private static Hitch hitch(float ms, float at, float cpu) {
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
		return h;
	}

	/** All chunk sections in view are built. */
	private static boolean ready(Minecraft client) {
		return dev.nitrogenium.compat.Compat.SODIUM || client.levelRenderer.hasRenderedAllSections();
	}

	private static void finish(Minecraft client) {
		BenchResult r = new BenchResult();
		for (int i = 0; i < RUNS; i++) r.runs[i] = BenchStats.fps(MS[i], N[i]);
		r.fpsOff = (r.runs[0] + r.runs[3]) / 2;
		r.fpsOn = (r.runs[1] + r.runs[2]) / 2;
		r.lowOff = both(0, 3, BenchStats::low1);
		r.lowOn = both(1, 2, BenchStats::low1);
		r.lows = new double[RUNS];
		for (int i = 0; i < RUNS; i++) r.lows[i] = BenchStats.low1(MS[i], N[i]);
		r.p99Off = both(0, 3, BenchStats::p99);
		r.p99On = both(1, 2, BenchStats::p99);
		r.hitches = new java.util.ArrayList<>();
		for (Hitch h : HITCHES) {
			// "far longer than usual" is judged against the run itself, known only now
			if (Hitch.is(h.ms, (float) BenchStats.median(MS[h.run], N[h.run])) && r.hitches.size() < MAX_HITCHES) r.hitches.add(h);
		}
		r.medianOff = both(0, 3, BenchStats::median);
		r.medianOn = both(1, 2, BenchStats::median);
		r.workOff = 1000 / r.fpsOff - (SWAP[0] + SWAP[3]) / Math.max(1, N[0] + N[3]);
		r.workOn = 1000 / r.fpsOn - (SWAP[1] + SWAP[2]) / Math.max(1, N[1] + N[2]);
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
		restore(client);
		client.setScreen(new BenchmarkScreen(null));
	}

	private interface Stat {
		double of(float[] ms, int n);
	}

	private static double both(int a, int b, Stat s) {
		return (s.of(MS[a], N[a]) + s.of(MS[b], N[b])) / 2;
	}

	private static void stop(Minecraft client, String message) {
		restore(client);
		Ui.overlay(client, Component.translatable(message));
		Nitrogenium.LOGGER.info("[Nitrogenium] Benchmark stopped ({})", message);
	}

	/** The player's own settings again. */
	private static void restore(Minecraft client) {
		running = false;
		NitrogeniumConfig.set(userConfig);
		NitrogeniumConfig.holdSaving(false);
		client.options.framerateLimit().set(userLimit);
		client.options.enableVsync().set(userVsync);
		if (client.player != null) {
			client.player.setYRot(yaw0);
			client.player.setXRot(0);
		}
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
		double part = measuring ? (1 + Math.min(1, t / (2 * TURN)) * 2) / 3 : Math.min(1, t / TURN) / 3;
		Component text = Component.translatable("nitrogenium.bench.progress", (int) Math.round((run + part) / RUNS * 100));
		int w = client.font.width(text) + 16, x = (c.guiWidth() - w) / 2, y = c.guiHeight() / 4;
		CryoTheme.glass(c, x, y, w, 18, 0xD80B1017, CryoTheme.BORDER_HI);
		Ui.text(c, client.font, text, x + 8, y + 5, 0xFFFFFFFF, true);
	}
}
