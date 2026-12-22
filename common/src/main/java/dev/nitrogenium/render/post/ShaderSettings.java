package dev.nitrogenium.render.post;

/**
 * Every parameter of the built-in shaders. Stored inside {@code config/nitrogenium.json} as the
 * {@code shaders} object. A preset only writes these values; touching any of them afterwards
 * switches the preset to {@link Preset#CUSTOM}.
 */
public final class ShaderSettings {
	/** Quality levels. */
	public enum Preset { OFF, LOW, MEDIUM, HIGH, ULTRA, CUSTOM }

	/** Colour looks, independent of quality. */
	public enum Look { NEUTRAL, WARM, COLD, CINEMATIC, VIVID, NOIR, CUSTOM }

	public enum Tonemap { NONE, ACES, FILMIC, REINHARD, AGX, NATURAL }

	public enum FogColorMode { AUTO, CUSTOM }

	public enum ShadowRes {
		R512(512), R1024(1024), R2048(2048), R4096(4096);

		public final int size;

		ShadowRes(int size) {
			this.size = size;
		}
	}

	public boolean enabled = false;
	public Preset preset = Preset.OFF;
	public Look look = Look.NEUTRAL;

	// tone and exposure
	public Tonemap tonemap = Tonemap.NATURAL;
	/** Bumped when the looks change, so stored looks are re-applied once. */
	public int lookVersion = 0;
	public static final int LOOK_VERSION = 2;
	public double exposure = 0.0;      // stops, -2..2
	public double whitePoint = 1.6;    // 1..4

	// color grading
	public double brightness = 0.0;    // -0.3..0.3
	public double contrast = 1.0;      // 0.5..1.6
	public double saturation = 1.0;    // 0..2
	public double vibrance = 0.0;      // -1..1
	public double gamma = 1.0;         // 0.6..1.6
	public double temperature = 0.0;   // -1 (cold) .. 1 (warm)
	public double tint = 0.0;          // -1 (green) .. 1 (magenta)
	public double shadowHue = 220;     // 0..360
	public double shadowTone = 0.0;    // 0..1
	public double highlightHue = 40;   // 0..360
	public double highlightTone = 0.0; // 0..1

	// bloom
	public boolean bloom = true;
	public double bloomIntensity = 0.35; // 0..2
	public double bloomThreshold = 0.75; // 0..1
	public double bloomSoftness = 0.5;   // 0..1
	public int bloomRadius = 5;          // 2..7 mip levels

	// fog
	public boolean fog = false;
	public double fogDensity = 0.25;     // 0..1
	public double fogStart = 0.3;        // fraction of render distance 0..1
	public double fogHeight = 0.0;       // 0..1 how much fog stays near the ground
	public FogColorMode fogColorMode = FogColorMode.AUTO;
	public double fogHue = 210;
	public double fogSaturation = 0.25;
	public double fogBrightness = 0.8;
	public double fogSky = 0.3;          // how much the sky is fogged 0..1

	// lens and screen
	public double vignette = 0.14;        // 0..1
	public double vignetteRadius = 0.6;  // 0.2..1.2 (where darkening starts, 1 = corner)
	public double vignetteSoftness = 0.5;
	public double sharpen = 0.0;         // 0..1
	public double chromaticAberration = 0.0; // 0..1
	public double filmGrain = 0.0;       // 0..1
	public double outline = 0.0;         // 0..1
	public double outlineThickness = 1.0; // 1..3 px

	// lighting
	public double sunLighting = 0.7;     // 0..1 directional sun, warm light / cool shade
	public double torchWarmth = 0.6;     // 0..1 warm block light
	public boolean coloredLight = true;  // per-source light colors (torch orange, soul blue, redstone red...)

	// terrain (waving, water)
	public boolean waving = true;
	public double wavingLeaves = 0.5;    // 0..1
	public double wavingPlants = 0.6;    // 0..1
	public double windSpeed = 1.0;       // 0.2..3
	public boolean water = true;
	public double waterWaves = 0.5;      // 0..1
	public double waterRipples = 0.6;    // 0..1
	public double waterReflection = 0.75; // 0..1
	public double waterClarity = 0.3;    // 0..1
	public double waterTintHue = 190;
	public double waterTintStrength = 0.0;

	// sky
	public boolean sunRays = true;
	public double sunRaysIntensity = 0.5; // 0..2
	public double sunRaysLength = 0.6;    // 0.2..1
	public double sunGlow = 0.4;          // 0..1
	public double skyEnhance = 0.4;       // 0..1

	// shadows
	public boolean shadows = false;
	public double shadowStrength = 0.45;  // 0..1
	public double shadowDistance = 64;    // 24..160 blocks
	public ShadowRes shadowResolution = ShadowRes.R2048;
	public double shadowSoftness = 0.5;   // 0..1
	public int shadowInterval = 1;        // redraw every N frames, 1..4
	public boolean shadowLeaves = true;
	public boolean entityShadows = true;
	public boolean ownShadow = true;

	// temporal anti-aliasing
	public boolean taa = true;
	public double taaSharpness = 0.3;  // 0..1

	// clouds
	public boolean clouds = true;
	public double cloudCoverage = 0.45;   // 0..1
	public double cloudDensity = 0.6;     // 0..1
	public double cloudHeight = 192;      // 96..320
	public double cloudThickness = 60;    // 16..160
	public double cloudSpeed = 1.0;       // 0..4
	public int cloudSteps = 20;           // 8..48

	// volumetric light
	public boolean volumetricLight = true;
	public double volumetricStrength = 0.5; // 0..2
	public int volumetricSteps = 16;        // 8..32

	// reflections
	public boolean reflections = true;
	public double reflectionStrength = 0.8; // 0..1
	public int reflectionSteps = 24;        // 8..48

	// performance
	public boolean autoReduce = true;    // governor drops bloom/aberration/sharpen when FPS falls

	public void sanitize() {
		if (preset == null) preset = enabled ? Preset.MEDIUM : Preset.OFF;
		if (look == null) look = Look.NEUTRAL;
		if (tonemap == null) tonemap = Tonemap.NATURAL;
		if (lookVersion < LOOK_VERSION) {
			lookVersion = LOOK_VERSION;
			if (look != Look.CUSTOM) applyLook(look);
			if (preset != Preset.OFF && preset != Preset.CUSTOM) {
				boolean on = enabled;
				apply(preset);
				enabled = on;
			}
		}
		if (fogColorMode == null) fogColorMode = FogColorMode.AUTO;
		if (shadowResolution == null) shadowResolution = ShadowRes.R2048;
		shadowStrength = clamp(shadowStrength, 0, 1);
		shadowDistance = clamp(shadowDistance, 24, 160);
		shadowSoftness = clamp(shadowSoftness, 0, 1);
		shadowInterval = (int) clamp(shadowInterval, 1, 4);
		reflectionStrength = clamp(reflectionStrength, 0, 1);
		taaSharpness = clamp(taaSharpness, 0, 1);
		cloudCoverage = clamp(cloudCoverage, 0, 1);
		cloudDensity = clamp(cloudDensity, 0, 1);
		cloudHeight = clamp(cloudHeight, 96, 320);
		cloudThickness = clamp(cloudThickness, 16, 160);
		cloudSpeed = clamp(cloudSpeed, 0, 4);
		cloudSteps = (int) clamp(cloudSteps, 8, 48);
		volumetricStrength = clamp(volumetricStrength, 0, 2);
		volumetricSteps = (int) clamp(volumetricSteps, 8, 32);
		reflectionSteps = (int) clamp(reflectionSteps, 8, 48);
		exposure = clamp(exposure, -2, 2);
		whitePoint = clamp(whitePoint, 1, 4);
		brightness = clamp(brightness, -0.3, 0.3);
		contrast = clamp(contrast, 0.5, 1.6);
		saturation = clamp(saturation, 0, 2);
		vibrance = clamp(vibrance, -1, 1);
		gamma = clamp(gamma, 0.6, 1.6);
		temperature = clamp(temperature, -1, 1);
		tint = clamp(tint, -1, 1);
		shadowHue = clamp(shadowHue, 0, 360);
		highlightHue = clamp(highlightHue, 0, 360);
		shadowTone = clamp(shadowTone, 0, 1);
		highlightTone = clamp(highlightTone, 0, 1);
		bloomIntensity = clamp(bloomIntensity, 0, 2);
		bloomThreshold = clamp(bloomThreshold, 0, 1);
		bloomSoftness = clamp(bloomSoftness, 0, 1);
		bloomRadius = (int) clamp(bloomRadius, 2, 7);
		fogDensity = clamp(fogDensity, 0, 1);
		fogStart = clamp(fogStart, 0, 1);
		fogHeight = clamp(fogHeight, 0, 1);
		fogHue = clamp(fogHue, 0, 360);
		fogSaturation = clamp(fogSaturation, 0, 1);
		fogBrightness = clamp(fogBrightness, 0, 1);
		fogSky = clamp(fogSky, 0, 1);
		vignette = clamp(vignette, 0, 1);
		vignetteRadius = clamp(vignetteRadius, 0.2, 1.2);
		vignetteSoftness = clamp(vignetteSoftness, 0.05, 1);
		sharpen = clamp(sharpen, 0, 1);
		chromaticAberration = clamp(chromaticAberration, 0, 1);
		filmGrain = clamp(filmGrain, 0, 1);
		outline = clamp(outline, 0, 1);
		outlineThickness = clamp(outlineThickness, 1, 3);
		sunLighting = clamp(sunLighting, 0, 1);
		torchWarmth = clamp(torchWarmth, 0, 1);
		wavingLeaves = clamp(wavingLeaves, 0, 1);
		wavingPlants = clamp(wavingPlants, 0, 1);
		windSpeed = clamp(windSpeed, 0.2, 3);
		waterWaves = clamp(waterWaves, 0, 1);
		waterRipples = clamp(waterRipples, 0, 1);
		waterReflection = clamp(waterReflection, 0, 1);
		waterClarity = clamp(waterClarity, 0, 1);
		waterTintHue = clamp(waterTintHue, 0, 360);
		waterTintStrength = clamp(waterTintStrength, 0, 1);
		sunRaysIntensity = clamp(sunRaysIntensity, 0, 2);
		sunRaysLength = clamp(sunRaysLength, 0.2, 1);
		sunGlow = clamp(sunGlow, 0, 1);
		skyEnhance = clamp(skyEnhance, 0, 1);
	}

	private static double clamp(double v, double lo, double hi) {
		return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
	}

	/** Quality level: decides which effects run and how heavy they are. Colours are left alone. */
	public void apply(Preset p) {
		preset = p;
		if (p == Preset.CUSTOM) return;
		enabled = p != Preset.OFF;
		if (p == Preset.OFF) return;
		int q = p.ordinal() - Preset.LOW.ordinal(); // 0 low .. 3 ultra
		// always on: cheap per-pixel work in the terrain shader and the single composite pass
		waving = true;
		water = true;
		sunLighting = 0.85;
		torchWarmth = 0.5;
		skyEnhance = 0.35;
		sharpen = 0.15;
		fog = true;
		fogDensity = 0.1;
		fogStart = 0.35;
		fogSky = 0.0;
		cloudCoverage = 0.45;
		cloudDensity = 0.7;
		fogHeight = 0.2;
		// half-resolution extras
		bloom = q >= 1;
		bloomRadius = q >= 2 ? 5 : 4;
		bloomIntensity = 0.3;
		sunRays = q >= 1;
		sunGlow = q >= 1 ? 0.35 : 0.2;
		clouds = q >= 1;
		cloudSteps = new int[]{8, 10, 16, 24}[q];
		reflections = q >= 1;
		reflectionSteps = new int[]{8, 10, 16, 24}[q];
		// the expensive part: a second world pass from the sun
		shadows = q >= 2;
		shadowResolution = q >= 3 ? ShadowRes.R2048 : ShadowRes.R1024;
		shadowDistance = q >= 3 ? 80 : 48;
		shadowInterval = q >= 3 ? 1 : 2;
		shadowStrength = 0.6;
		entityShadows = q >= 2;
		ownShadow = q >= 2;
		coloredLight = q >= 2;
		volumetricLight = q >= 3;
		volumetricSteps = 12;
		taa = q >= 3;
		autoReduce = true;
	}

	/** Colour look only (grading, tint, vignette, grain); effects and quality stay as they are. */
	public void applyLook(Look l) {
		look = l;
		if (l == Look.CUSTOM) return;
		tonemap = Tonemap.NATURAL;
		exposure = 0;
		whitePoint = 1.5;
		brightness = 0;
		contrast = 1.07;
		saturation = 1.15;
		vibrance = 0.2;
		gamma = 1.0;
		temperature = 0.03;
		tint = 0;
		shadowTone = 0;
		highlightTone = 0;
		vignette = 0.12;
		filmGrain = 0;
		chromaticAberration = 0;
		outline = 0;
		fogColorMode = FogColorMode.AUTO;
		waterTintStrength = 0;
		switch (l) {
			case WARM -> {
				temperature = 0.35;
				highlightHue = 32;
				highlightTone = 0.25;
				saturation = 1.12;
			}
			case COLD -> {
				temperature = -0.35;
				shadowHue = 215;
				shadowTone = 0.3;
				saturation = 0.98;
				waterTintHue = 200;
				waterTintStrength = 0.25;
			}
			case CINEMATIC -> {
				contrast = 1.12;
				saturation = 0.98;
				shadowHue = 200;
				shadowTone = 0.22;
				highlightHue = 35;
				highlightTone = 0.18;
				vignette = 0.2;
				filmGrain = 0.08;
			}
			case VIVID -> {
				exposure = 0.25;
				contrast = 1.1;
				saturation = 1.25;
				vibrance = 0.35;
			}
			case NOIR -> {
				saturation = 0;
				contrast = 1.25;
				vignette = 0.3;
				filmGrain = 0.2;
				outline = 0.3;
			}
			default -> {
			}
		}
	}

	/** Copies every look parameter (not enabled/preset/autoReduce). */
	private void copyLook(ShaderSettings s) {
		tonemap = s.tonemap;
		exposure = s.exposure;
		whitePoint = s.whitePoint;
		brightness = s.brightness;
		contrast = s.contrast;
		saturation = s.saturation;
		vibrance = s.vibrance;
		gamma = s.gamma;
		temperature = s.temperature;
		tint = s.tint;
		shadowHue = s.shadowHue;
		shadowTone = s.shadowTone;
		highlightHue = s.highlightHue;
		highlightTone = s.highlightTone;
		bloom = s.bloom;
		bloomIntensity = s.bloomIntensity;
		bloomThreshold = s.bloomThreshold;
		bloomSoftness = s.bloomSoftness;
		bloomRadius = s.bloomRadius;
		fog = s.fog;
		fogDensity = s.fogDensity;
		fogStart = s.fogStart;
		fogHeight = s.fogHeight;
		fogColorMode = s.fogColorMode;
		fogHue = s.fogHue;
		fogSaturation = s.fogSaturation;
		fogBrightness = s.fogBrightness;
		fogSky = s.fogSky;
		vignette = s.vignette;
		vignetteRadius = s.vignetteRadius;
		vignetteSoftness = s.vignetteSoftness;
		sharpen = s.sharpen;
		chromaticAberration = s.chromaticAberration;
		filmGrain = s.filmGrain;
		outline = s.outline;
		outlineThickness = s.outlineThickness;
		sunLighting = s.sunLighting;
		torchWarmth = s.torchWarmth;
		coloredLight = s.coloredLight;
		waving = s.waving;
		wavingLeaves = s.wavingLeaves;
		wavingPlants = s.wavingPlants;
		windSpeed = s.windSpeed;
		water = s.water;
		waterWaves = s.waterWaves;
		waterRipples = s.waterRipples;
		waterReflection = s.waterReflection;
		waterClarity = s.waterClarity;
		waterTintHue = s.waterTintHue;
		waterTintStrength = s.waterTintStrength;
		sunRays = s.sunRays;
		sunRaysIntensity = s.sunRaysIntensity;
		sunRaysLength = s.sunRaysLength;
		sunGlow = s.sunGlow;
		skyEnhance = s.skyEnhance;
		shadows = s.shadows;
		shadowStrength = s.shadowStrength;
		shadowDistance = s.shadowDistance;
		shadowResolution = s.shadowResolution;
		shadowSoftness = s.shadowSoftness;
		shadowInterval = s.shadowInterval;
		shadowLeaves = s.shadowLeaves;
		entityShadows = s.entityShadows;
		ownShadow = s.ownShadow;
		taa = s.taa;
		taaSharpness = s.taaSharpness;
		clouds = s.clouds;
		cloudCoverage = s.cloudCoverage;
		cloudDensity = s.cloudDensity;
		cloudHeight = s.cloudHeight;
		cloudThickness = s.cloudThickness;
		cloudSpeed = s.cloudSpeed;
		cloudSteps = s.cloudSteps;
		volumetricLight = s.volumetricLight;
		volumetricStrength = s.volumetricStrength;
		volumetricSteps = s.volumetricSteps;
		reflections = s.reflections;
		reflectionStrength = s.reflectionStrength;
		reflectionSteps = s.reflectionSteps;
	}
}
