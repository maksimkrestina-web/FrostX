package dev.nitrogenium.config;

import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.GameOptions;
import net.minecraft.particle.ParticlesMode;

/**
 * One-click profiles. Each preset sets both Nitrogenium options and the vanilla video options
 * that matter most on mobile GPUs.
 */
public enum Preset {
	BATTERY_SAVER(6, 5, ParticlesMode.MINIMAL, CloudRenderMode.OFF, false, true, 0, 0, 0.75, 30,
			30, 0.70, 0.50),
	BALANCED(10, 8, ParticlesMode.DECREASED, CloudRenderMode.FAST, true, true, 1, 2, 1.0, -1,
			60, 0.85, 0.60),
	MAX_FPS(8, 6, ParticlesMode.MINIMAL, CloudRenderMode.OFF, false, true, 0, 0, 0.75, -1,
			90, 0.75, 0.50),
	EXTREME_POTATO(4, 5, ParticlesMode.MINIMAL, CloudRenderMode.OFF, false, false, 0, 0, 0.5, -1,
			30, 0.50, 0.50);

	private final int viewDistance;
	private final int simulationDistance;
	private final ParticlesMode particles;
	private final CloudRenderMode clouds;
	private final boolean entityShadows;
	private final boolean smoothLighting;
	private final int biomeBlend;
	private final int mipmaps;
	private final double entityDistance;
	/** -1 = leave the user's FPS limit untouched. */
	private final int maxFps;
	private final int targetFps;
	private final double renderScale;
	private final double minRenderScale;

	Preset(int viewDistance, int simulationDistance, ParticlesMode particles, CloudRenderMode clouds,
			boolean entityShadows, boolean smoothLighting, int biomeBlend, int mipmaps, double entityDistance,
			int maxFps, int targetFps, double renderScale, double minRenderScale) {
		this.viewDistance = viewDistance;
		this.simulationDistance = simulationDistance;
		this.particles = particles;
		this.clouds = clouds;
		this.entityShadows = entityShadows;
		this.smoothLighting = smoothLighting;
		this.biomeBlend = biomeBlend;
		this.mipmaps = mipmaps;
		this.entityDistance = entityDistance;
		this.maxFps = maxFps;
		this.targetFps = targetFps;
		this.renderScale = renderScale;
		this.minRenderScale = minRenderScale;
	}

	public String translationKey() {
		return "nitrogenium.preset." + name().toLowerCase(java.util.Locale.ROOT);
	}

	public void apply(NitrogeniumConfig cfg, GameOptions options) {
		options.getViewDistance().setValue(viewDistance);
		options.getSimulationDistance().setValue(simulationDistance);
		options.getParticles().setValue(particles);
		options.getCloudRenderMode().setValue(clouds);
		options.getEntityShadows().setValue(entityShadows);
		options.getAo().setValue(smoothLighting);
		options.getBiomeBlendRadius().setValue(biomeBlend);
		options.getMipmapLevels().setValue(mipmaps);
		options.getEntityDistanceScaling().setValue(entityDistance);
		if (maxFps > 0) {
			options.getMaxFps().setValue(maxFps);
		}

		cfg.targetFps = targetFps;
		cfg.renderScale = renderScale;
		cfg.minRenderScale = minRenderScale;
		cfg.governorEnabled = true;
		boolean light = this == BATTERY_SAVER || this == EXTREME_POTATO;
		cfg.reservedCores = light ? 4 : 3;
		cfg.offHeapArenaCapMb = this == EXTREME_POTATO ? 128 : 256;
		cfg.entityLodDistance = switch (this) {
			case EXTREME_POTATO -> 24;
			case BATTERY_SAVER, MAX_FPS -> 32;
			case BALANCED -> 48;
		};
		cfg.compactVertexFormat = true;
		cfg.animatedTextureCulling = true;
		cfg.innerFaceCulling = true;
		cfg.asyncOcclusionCulling = true;
		cfg.lastPreset = name();
		cfg.sanitize();
	}

	public static Preset byName(String name) {
		for (Preset p : values()) {
			if (p.name().equals(name)) return p;
		}
		return null;
	}
}
