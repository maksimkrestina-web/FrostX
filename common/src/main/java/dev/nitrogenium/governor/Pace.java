package dev.nitrogenium.governor;

import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/**
 * Holds the frame rate asked for by taking away what is missed least, see {@link Steering} for when and how much. Nothing
 * here touches the player's own settings: what is taken away are factors that the parts concerned multiply with, so
 * there is nothing to put back afterwards and nothing that could end up in a file. Render thread only.
 */
public final class Pace {
	private static final long HALF = 500_000_000L;
	/** Share of the particles, and of the distance of mobs, for every step of the processor's dial. */
	private static final float[] PARTICLES = {1, 0.7f, 0.45f, 0.3f, 0.2f}, ENTITIES = {1, 0.9f, 0.8f, 0.7f, 0.6f};

	private static final Steering steering = new Steering();
	private static long began;
	private static int frames;
	private static float time, waited, paused, usual, pauses;

	private Pace() {
	}

	/** At the start of every frame. */
	public static void frame(Minecraft client) {
		long now = System.nanoTime();
		float ms = Frames.frame(now), pause = 0;
		if (ms > 3 && ms > usual * 1.5f) paused += pause = Pauses.since();
		Phases.close(now, ms, usual, pause);
		if (ms > 0) {
			usual += (ms - usual) * (usual == 0 ? 1 : 0.05f);
			frames++;
			time += ms;
			waited += Math.min(ms, Phases.waited());
		}
		if (now - began < HALF) return;
		began = now;
		halfSecond(client, now);
		frames = 0;
		time = waited = paused = 0;
	}

	private static void halfSecond(Minecraft client, long now) {
		pauses = paused += Pauses.since();
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.governorEnabled) {
			if (steering.taken[Steering.CPU] + steering.taken[Steering.GPU] > 0) steering.reset();
			return;
		}
		boolean resolution = cfg.dynamicResolution && Compat.renderScaleAllowed();
		steering.reach(Lighting.canReduce() ? 1 : 0, cfg.renderScale, resolution ? Math.min(cfg.minRenderScale, cfg.renderScale) : cfg.renderScale);
		// menus and loading say nothing about the game
		if (client.level == null || client.screen != null || frames < 3) {
			steering.start(1);
			return;
		}
		// a pause of the garbage collector is no reason for a smaller picture
		steering.halfSecond(now, Math.max(0, time - paused) / frames, waited / time, target(client, cfg),
				cfg.thermalAware && ThermalProbe.isHot(), cfg.thermalAware && ThermalProbe.isWarm());
	}

	/** The time a frame may take. The game's own limits come first: a frame rate it is not allowed to reach is not worth anything. */
	private static float target(Minecraft client, NitrogeniumConfig cfg) {
		Options o = client.options;
		int fps = cfg.targetFps, limit = o.framerateLimit().get();
		if (limit > 0 && limit < 260) fps = Math.min(fps, limit);
		if (o.enableVsync().get()) {
			int screen = client.getWindow().getRefreshRate();
			if (screen > 0) fps = Math.min(fps, screen);
		}
		return 1000f / Math.max(10, fps);
	}

	/** Frames take clearly longer than they may, for whatever reason. */
	public static boolean late(Minecraft client) {
		return usual > target(client, NitrogeniumConfig.get()) * 1.2f;
	}

	/** Everything back at once, as before a measurement. */
	public static void reset() {
		steering.reset();
	}

	/** Steps taken on the processor's side: fewer particles, mobs drawn from nearer. */
	public static int cpu() {
		return steering.taken[Steering.CPU];
	}

	/** Steps taken on the graphics card's side: expensive parts of the shaders off, then a lower resolution. */
	public static int gpu() {
		return steering.taken[Steering.GPU];
	}

	/** What held the frames up when something was last taken away: none, cpu, gpu or thermal. */
	public static String brake() {
		return steering.brake.name().toLowerCase(java.util.Locale.ROOT);
	}

	/** Share of the new particles to let through. */
	public static float particles() {
		return PARTICLES[cpu()];
	}

	/** Factor for the distance from which mobs and other things are drawn. */
	public static float entities() {
		return ENTITIES[cpu()];
	}

	/** Resolution of the world. */
	public static double scale() {
		if (dev.nitrogenium.film.Film.drawing()) return 1;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return cfg.governorEnabled && cfg.dynamicResolution ? Math.min(cfg.renderScale, steering.scale()) : cfg.renderScale;
	}

	/** Milliseconds of pauses of the garbage collector in the last half second. */
	public static float pauses() {
		return pauses;
	}
}
