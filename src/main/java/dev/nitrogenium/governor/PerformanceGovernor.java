package dev.nitrogenium.governor;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.particle.ParticlesMode;

/**
 * Adaptive frame-time governor.
 * <p>
 * Every 500 ms it looks at the average and 99th-percentile frame time of the frames rendered in
 * that window plus the time lost to GC. When the game misses the target it steps the quality
 * level down (lower 3D render scale, fewer particles, shorter entity render distance); after
 * several healthy windows, and only if the device is not thermally hot, it steps back up.
 * <p>
 * Particle and entity-distance changes are reversible: the user's own values are remembered as a
 * baseline and restored when the level returns to 0, when an options screen opens and when the
 * game closes, so degraded values are never written to options.txt as the user's choice.
 * <p>
 * Render thread only.
 */
public final class PerformanceGovernor {
	public static final int MAX_LEVEL = 6;
	private static final long WINDOW_NANOS = 500_000_000L;
	private static final int BAD_WINDOWS_TO_DROP = 2;
	private static final int GOOD_WINDOWS_TO_RAISE = 8;
	private static final long COOLDOWN_NANOS = 1_500_000_000L;

	private static final PerformanceGovernor INSTANCE = new PerformanceGovernor();

	private final FrameTimeTracker frames = new FrameTimeTracker();
	private final GcMonitor gc = new GcMonitor();
	private final GcMonitor frameGc = new GcMonitor();
	private long lastFrameNanos;

	private int level;
	private long windowStart;
	private long windowStartFrames;
	private long lastChange;
	private int badWindows;
	private int goodWindows;

	// telemetry (refreshed every 250 ms for the HUD)
	private long telemetryStamp;
	private float hudFps;
	private float hudOnePercentLowFps;
	private float hudFrameMs;
	private float lastGcFraction;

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

		if (now - telemetryStamp >= 250_000_000L) {
			telemetryStamp = now;
			frames.compute(FrameTimeTracker.CAPACITY, 1000f);
			hudFps = frames.avgMs() > 0f ? 1000f / frames.avgMs() : 0f;
			hudFrameMs = frames.avgMs();
			frames.compute(300, Float.MAX_VALUE);
			hudOnePercentLowFps = frames.p99Ms() > 0f ? 1000f / frames.p99Ms() : 0f;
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
		lastGcFraction = (float) (gcMs * 1_000_000.0 / windowNanos);

		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.governorEnabled) {
			if (level != 0) setLevel(client, 0, cfg);
			return;
		}
		// Menus, pause and loading have unrepresentative frame times: hold the current level.
		if (client.world == null || client.currentScreen != null || windowFrames < 3) {
			badWindows = 0;
			goodWindows = 0;
			return;
		}

		frames.compute(windowFrames, Float.MAX_VALUE);
		float target = targetFrameMs(client, cfg);
		float avg = frames.avgMs();
		float p99 = frames.p99Ms();
		boolean gcSpike = lastGcFraction > 0.08f;
		boolean bad = avg > target * 1.15f || p99 > target * 1.8f || gcSpike;
		boolean good = avg < target * 0.85f && p99 < target * 1.25f && !gcSpike;

		if (bad) {
			badWindows++;
			goodWindows = 0;
		} else if (good) {
			goodWindows++;
			badWindows = 0;
		} else {
			badWindows = 0;
			goodWindows = 0;
		}

		boolean cooled = now - lastChange >= COOLDOWN_NANOS;
		if (badWindows >= BAD_WINDOWS_TO_DROP && level < MAX_LEVEL && cooled) {
			setLevel(client, level + 1, cfg);
			lastChange = now;
			badWindows = 0;
		} else if (goodWindows >= GOOD_WINDOWS_TO_RAISE && level > 0 && cooled
				&& !(cfg.thermalAware && ThermalProbe.isHot())) {
			setLevel(client, level - 1, cfg);
			lastChange = now;
			goodWindows = 0;
		} else if (level == 0) {
			NitrogeniumRuntime.requestRenderScale(cfg.renderScale);
		}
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

	private void setLevel(MinecraftClient client, int newLevel, NitrogeniumConfig cfg) {
		level = Math.max(0, Math.min(MAX_LEVEL, newLevel));
		GameOptions o = client.options;
		SimpleOption<ParticlesMode> particles = o.getParticles();
		SimpleOption<Double> entityDistance = o.getEntityDistanceScaling();

		if (level == 0) {
			restoreBaselineInternal(o);
			NitrogeniumRuntime.requestRenderScale(cfg.renderScale);
			return;
		}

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
		if (level >= 4) wanted = ParticlesMode.MINIMAL;
		else if (level >= 2 && rank(baseParticles) < rank(ParticlesMode.DECREASED)) wanted = ParticlesMode.DECREASED;
		double wantedEntity = Math.max(0.5, Math.min(baseEntityDistance, baseEntityDistance * (1.0 - 0.1 * level)));

		particles.setValue(wanted);
		entityDistance.setValue(wantedEntity);
		setParticles = particles.getValue();
		setEntityDistance = entityDistance.getValue();

		double scale = cfg.dynamicResolution
				? Math.max(Math.min(cfg.minRenderScale, cfg.renderScale), cfg.renderScale - 0.08 * level)
				: cfg.renderScale;
		NitrogeniumRuntime.requestRenderScale(scale);
	}

	/** Puts the user's own values back (options screen opened, governor disabled, game closing). */
	public void restoreBaseline(MinecraftClient client) {
		if (level != 0 || hasBaseline) {
			level = 0;
			badWindows = 0;
			goodWindows = 0;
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

	public int level() {
		return level;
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

	public float gcFraction() {
		return lastGcFraction;
	}

	public boolean gcMonitorAvailable() {
		return gc.available();
	}
}
