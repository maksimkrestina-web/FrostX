package dev.nitrogenium.governor;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.particle.ParticlesMode;

/**
 * Adaptive frame-time governor.
 * <p>
 * Every 500 ms it looks at the frames rendered in that window (average and 99th percentile frame
 * time), the time lost to GC pauses, how much of the frame the render thread waits for the GPU in
 * the buffer swap, and the device temperature. {@link GovernorPolicy} turns that into two separate
 * quality ladders with hysteresis and cooldowns:
 * <ul>
 *   <li>CPU axis (CPU-bound or GC-bound): fewer particles, shorter entity distance, smaller chunk
 *       upload budget;</li>
 *   <li>GPU axis (GPU-bound or thermal-bound): the built-in shaders' heavy effects off, then a lower
 *       3D render scale.</li>
 * </ul>
 * so a GPU problem no longer costs particles and a GC problem no longer costs resolution.
 * <p>
 * Particle and entity-distance changes are reversible: the user's own values are remembered as a
 * baseline and restored when the CPU axis returns to 0, when an options screen opens and when the
 * game closes, so degraded values are never written to options.txt as the user's choice.
 * <p>
 * Render thread only.
 */
public final class PerformanceGovernor {
	/** Highest value {@link #level()} can report. */
	public static final int MAX_LEVEL = GovernorPolicy.AXIS_MAX;
	private static final long WINDOW_NANOS = 500_000_000L;
	private static final long TELEMETRY_NANOS = 250_000_000L;
	/** HUD statistics cover up to the last 10 seconds. */
	private static final float STATS_SPAN_MS = 10_000f;

	private static final PerformanceGovernor INSTANCE = new PerformanceGovernor();

	private final FrameTimeTracker frames = new FrameTimeTracker();
	private final GcMonitor gc = new GcMonitor();
	private final GcMonitor frameGc = new GcMonitor();
	private final GovernorPolicy policy = new GovernorPolicy();
	private long lastFrameNanos;

	private long windowStart;
	private long windowStartFrames;
	private int appliedCpu = -1, appliedGpu = -1;

	// telemetry (refreshed every 250 ms for the HUD)
	private long telemetryStamp;
	private float hudFps;
	private float hudOnePercentLowFps;
	private float hudPointOnePercentLowFps;
	private float hudFrameMs;
	private float hudMedianMs, hudP95Ms, hudP99Ms;
	private float lastGcFraction;
	private long lastGcCount;

	// baseline of the user's own values while the governor has lowered them
	private boolean hasBaseline;
	private ParticlesMode baseParticles;
	private double baseEntityDistance;
	private ParticlesMode setParticles;
	private double setEntityDistance;

	private PerformanceGovernor() {
	}

	public static PerformanceGovernor get() {
		return INSTANCE;
	}

	/** Called from the start of {@code MinecraftClient#render(boolean)}. */
	public void onFrame(MinecraftClient client) {
		long now = System.nanoTime();
		frames.onFrameStart(now);
		if (lastFrameNanos != 0L) {
			float frameMs = (now - lastFrameNanos) / 1_000_000f;
			long gcNow = frameGc.deltaMs();
			FrameProfiler.endFrame(frameMs, hudFrameMs > 0f ? hudFrameMs : frameMs, gcNow);
		}
		lastFrameNanos = now;

		if (now - telemetryStamp >= TELEMETRY_NANOS) {
			telemetryStamp = now;
			// average FPS over the last second
			frames.compute(FrameTimeTracker.CAPACITY, 1000f);
			hudFps = frames.avgFps();
			hudFrameMs = frames.avgMs();
			// distribution over the last 10 seconds: enough frames for a meaningful 0.1 % low
			frames.compute(FrameTimeTracker.CAPACITY, STATS_SPAN_MS);
			hudOnePercentLowFps = frames.onePercentLowFps();
			hudPointOnePercentLowFps = frames.pointOnePercentLowFps();
			hudMedianMs = frames.medianMs();
			hudP95Ms = frames.p95Ms();
			hudP99Ms = frames.p99Ms();
		}

		if (windowStart == 0L) {
			windowStart = now;
			windowStartFrames = frames.framesTotal();
			return;
		}
		if (now - windowStart < WINDOW_NANOS) return;

		long windowNanos = now - windowStart;
		int windowFrames = (int) Math.min(Integer.MAX_VALUE, frames.framesTotal() - windowStartFrames);
		windowStart = now;
		windowStartFrames = frames.framesTotal();
		long gcMs = gc.deltaMs();
		lastGcCount = gc.deltaCount();
		lastGcFraction = (float) (gcMs * 1_000_000.0 / windowNanos);

		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.governorEnabled) {
			if (policy.level() != 0 || hasBaseline) {
				policy.reset();
				apply(client, cfg);
			}
			return;
		}
		// Menus, pause and loading have unrepresentative frame times: hold the current levels.
		if (client.world == null || client.currentScreen != null || windowFrames < 3) {
			policy.hold();
			return;
		}

		frames.compute(windowFrames, Float.MAX_VALUE);
		float target = targetFrameMs(client, cfg);
		boolean thermal = cfg.thermalAware;
		policy.gpuUseful = cfg.dynamicResolution || dev.nitrogenium.render.post.PostProcessor.autoReduceAvailable();
		boolean changed = policy.window(now, frames.avgMs(), frames.p99Ms(), target, lastGcFraction,
				FrameProfiler.swapShare(), thermal && ThermalProbe.isHot(), thermal && ThermalProbe.isWarm());
		if (changed || appliedCpu != policy.cpu || appliedGpu != policy.gpu) apply(client, cfg);
		else if (policy.gpu == 0) NitrogeniumRuntime.requestRenderScale(cfg.renderScale);
	}

	/**
	 * Target frame time. A lower FPS cap (options or vsync) wins, otherwise the governor would keep
	 * degrading quality chasing a frame rate the game is not allowed to reach.
	 */
	private static float targetFrameMs(MinecraftClient client, NitrogeniumConfig cfg) {
		int fps = cfg.targetFps;
		GameOptions o = client.options;
		int cap = o.getMaxFps().getValue();
		if (cap > 0 && cap < 260) fps = Math.min(fps, cap);
		if (o.getEnableVsync().getValue()) {
			int refresh = client.getWindow().getRefreshRate();
			if (refresh > 0) fps = Math.min(fps, refresh);
		}
		return 1000f / Math.max(10, fps);
	}

	/** Puts the policy's CPU and GPU steps into effect. */
	private void apply(MinecraftClient client, NitrogeniumConfig cfg) {
		int cpu = policy.cpu, gpu = policy.gpu;
		appliedCpu = cpu;
		appliedGpu = gpu;
		GameOptions o = client.options;

		if (cpu == 0) {
			restoreBaselineInternal(o);
		} else {
			SimpleOption<ParticlesMode> particles = o.getParticles();
			SimpleOption<Double> entityDistance = o.getEntityDistanceScaling();
			if (!hasBaseline) {
				baseParticles = particles.getValue();
				baseEntityDistance = entityDistance.getValue();
				hasBaseline = true;
			} else {
				// The user changed a value while we were active: adopt it as the new baseline.
				if (particles.getValue() != setParticles) baseParticles = particles.getValue();
				if (Math.abs(entityDistance.getValue() - setEntityDistance) > 1.0E-6) baseEntityDistance = entityDistance.getValue();
			}
			ParticlesMode wanted = baseParticles;
			if (cpu >= 3) wanted = ParticlesMode.MINIMAL;
			else if (rank(baseParticles) < rank(ParticlesMode.DECREASED)) wanted = ParticlesMode.DECREASED;
			double wantedEntity = Math.max(0.5, Math.min(baseEntityDistance, baseEntityDistance * (1.0 - 0.125 * cpu)));
			particles.setValue(wanted);
			entityDistance.setValue(wantedEntity);
			setParticles = particles.getValue();
			setEntityDistance = entityDistance.getValue();
		}

		// GPU step 1 only switches the shaders' heavy effects off (see PostProcessor); steps 2..4 lower
		// the render scale 0.08 each, never below the configured minimum.
		int scaleSteps = Math.max(0, gpu - 1);
		if (!dev.nitrogenium.render.post.PostProcessor.autoReduceAvailable()) scaleSteps = gpu;
		double scale = cfg.dynamicResolution && scaleSteps > 0
				? Math.max(Math.min(cfg.minRenderScale, cfg.renderScale), cfg.renderScale - 0.08 * scaleSteps)
				: cfg.renderScale;
		NitrogeniumRuntime.requestRenderScale(scale);
	}

	/** Puts the user's own values back (options screen opened, governor disabled, game closing). */
	public void restoreBaseline(MinecraftClient client) {
		if (policy.level() != 0 || hasBaseline) {
			policy.reset();
			appliedCpu = 0;
			appliedGpu = 0;
			restoreBaselineInternal(client.options);
			NitrogeniumRuntime.requestRenderScale(NitrogeniumConfig.get().renderScale);
		}
	}

	private void restoreBaselineInternal(GameOptions o) {
		if (!hasBaseline) return;
		// Only restore values the user did not change in the meantime.
		if (o.getParticles().getValue() == setParticles) o.getParticles().setValue(baseParticles);
		if (Math.abs(o.getEntityDistanceScaling().getValue() - setEntityDistance) < 1.0E-6) {
			o.getEntityDistanceScaling().setValue(baseEntityDistance);
		}
		hasBaseline = false;
	}

	// values swapped back to the user's own for the duration of one GameOptions.write()
	private boolean writeSwappedParticles, writeSwappedEntity;

	/**
	 * Start of {@code GameOptions.write()}: put the user's own values in place for the file, but only
	 * those the governor set and the user has not changed since. Render thread only (the governor
	 * state is not shared); a write from another thread is left alone.
	 */
	public void beforeOptionsWrite(GameOptions o) {
		writeSwappedParticles = false;
		writeSwappedEntity = false;
		if (!hasBaseline || !onRenderThread()) return;
		if (o.getParticles().getValue() == setParticles && baseParticles != setParticles) {
			o.getParticles().setValue(baseParticles);
			writeSwappedParticles = true;
		}
		double entity = o.getEntityDistanceScaling().getValue();
		if (Math.abs(entity - setEntityDistance) < 1.0E-6 && Math.abs(baseEntityDistance - setEntityDistance) > 1.0E-6) {
			o.getEntityDistanceScaling().setValue(baseEntityDistance);
			writeSwappedEntity = true;
		}
	}

	/** End of {@code GameOptions.write()}: the governor's values again. */
	public void afterOptionsWrite(GameOptions o) {
		if (writeSwappedParticles) o.getParticles().setValue(setParticles);
		if (writeSwappedEntity) o.getEntityDistanceScaling().setValue(setEntityDistance);
		writeSwappedParticles = false;
		writeSwappedEntity = false;
	}

	private static boolean onRenderThread() {
		MinecraftClient client = MinecraftClient.getInstance();
		return client != null && client.isOnThread();
	}

	private static int rank(ParticlesMode mode) {
		if (mode == ParticlesMode.ALL) return 0;
		if (mode == ParticlesMode.DECREASED) return 1;
		return 2;
	}

	/** Recent frame times for graphs (render thread only). */
	public int copyRecentFrames(float[] out) {
		return frames.copyRecent(out);
	}

	/** Overall step (the higher of the two axes), 0 = nothing lowered. */
	public int level() {
		return policy.level();
	}

	/** CPU-axis step: particles, entity distance, chunk upload budget. */
	public int cpuLevel() {
		return policy.cpu;
	}

	/** GPU-axis step: shader effects (1+), render scale (2+). */
	public int gpuLevel() {
		return policy.gpu;
	}

	/** What the last slow window was attributed to: none, cpu, gpu, gc or thermal. */
	public String bottleneck() {
		return policy.bottleneck.name().toLowerCase(java.util.Locale.ROOT);
	}

	public float hudFps() {
		return hudFps;
	}

	public float hudOnePercentLowFps() {
		return hudOnePercentLowFps;
	}

	public float hudFrameMs() {
		return hudFrameMs;
	}

	/** Average frame rate of the slowest 0.1 % of the frames of the last 10 seconds. */
	public float hudPointOnePercentLowFps() {
		return hudPointOnePercentLowFps;
	}

	public float hudMedianMs() {
		return hudMedianMs;
	}

	public float hudP95Ms() {
		return hudP95Ms;
	}

	public float hudP99Ms() {
		return hudP99Ms;
	}

	/** Pausing collections during the last 500 ms window. */
	public long gcCount() {
		return lastGcCount;
	}

	public float gcFraction() {
		return lastGcFraction;
	}

	public boolean gcMonitorAvailable() {
		return gc.available();
	}
}
