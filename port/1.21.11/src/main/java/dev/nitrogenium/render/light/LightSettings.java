package dev.nitrogenium.render.light;

import java.util.Locale;

/**
 * Settings of the built-in shaders, stored as the {@code shaders} object of {@code config/nitrogenium.json}. A
 * quality level or a look only writes these values; changing one of them by hand turns it into "Custom".
 */
public final class LightSettings {
	/** How much work the graphics card gets. */
	public enum Preset { OFF, LOW, MEDIUM, HIGH, ULTRA, CUSTOM }

	/** Colours, independent of quality. */
	public enum Look { NEUTRAL, WARM, COLD, CINEMATIC, VIVID, NOIR, NOON, SUMMER, NEON, CODE, DUNE, BLOOD, DEEP, STONE, OTHER, FILM, NIGHTCAM, CUSTOM }

	/** Size of a shadow map, how many of them, and how often they are read for one pixel. */
	public enum Shadows {
		OFF(0, 0, 1, 0), LOW(1024, 2, 4, 0), MEDIUM(1536, 3, 6, 4), HIGH(2048, 3, 9, 6), ULTRA(3072, 3, 16, 10);

		public final int size, maps, taps, search;

		Shadows(int size, int maps, int taps, int search) {
			this.size = size;
			this.maps = maps;
			this.taps = taps;
			this.search = search;
		}
	}

	/** Steps of the effects that march through the air or over the screen. */
	public enum Detail {
		LOW(14, 10, 6, 6), MEDIUM(20, 14, 9, 8), HIGH(28, 24, 14, 12), ULTRA(40, 36, 20, 18);

		public final int clouds, mirror, beams, corners;

		Detail(int clouds, int mirror, int beams, int corners) {
			this.clouds = clouds;
			this.mirror = mirror;
			this.beams = beams;
			this.corners = corners;
		}
	}

	private static final int VERSION = 3;
	/** Bumped when stored values lose their meaning: the quality level and the look are then applied again. */
	public int version = 0;

	public boolean enabled = false;
	public Preset preset = Preset.HIGH;
	public Look look = Look.NEUTRAL;
	/** The style whose sky and mood are shown; stays when single colours are changed after choosing it. */
	public Look mood = Look.NEUTRAL;
	/** Beams and corner shading pause while the frame rate is too low (see Pace). */
	public boolean autoReduce = true;

	// light: 1 = as designed
	public double sunLight = 1.0;       // 0.4..1.8
	public double skyLight = 1.0;       // 0.4..1.8
	public double lampLight = 1.0;      // 0.3..2
	public double caveLight = 1.0;      // 0..4: how much is left to see in full darkness
	public boolean coloredLight = true; // torches orange, soul fire blue, redstone red
	public boolean handLight = true;    // a torch in the hand lights the way

	// shadows
	public Shadows shadows = Shadows.HIGH;
	public double shadowDistance = 160; // 48..256 blocks
	public double shadowSoftness = 0.5; // 0..1
	public boolean entityShadows = true;
	public boolean ownShadow = true;
	public double corners = 1.0;        // 0..1, 0 = off

	// sky and air
	public boolean clouds = true;
	public double cloudCover = 0.42;    // 0..1
	public double cloudHeight = 240;    // 160..400
	public double haze = 1.0;           // 0..3
	public double beams = 1.0;          // 0..2, 0 = off

	// water, wind, rain
	public boolean mirror = true;       // the world in the water, not only the sky
	public double waves = 1.0;          // 0..2
	public double clarity = 0.55;       // 0..1
	public double windLeaves = 1.0;     // 0..2
	public double windPlants = 1.0;     // 0..2
	public boolean wetGround = true;

	public Detail detail = Detail.HIGH;

	// picture
	public boolean smoothEdges = true;  // frames are averaged (TAA)
	public boolean smartScale = true;   // below 100 % the picture is put together from several frames instead of stretched
	public double sharpness = 0.45;     // 0..1
	public double glow = 1.0;           // 0..2
	public double exposure = 0.0;       // stops, -2..2
	public double adaptation = 0.55;    // 0..1: how far the eye gets used to the dark
	public double contrast = 1.0;       // 0.7..1.4
	public double saturation = 1.04;    // 0..1.6
	public double warmth = 0.0;         // -1 cold .. 1 warm
	public double shadowHue = 220, shadowTone = 0.0;      // tint of dark parts
	public double highlightHue = 40, highlightTone = 0.0; // tint of bright parts
	public double vignette = 0.12;      // 0..1
	public double grain = 0.0;          // 0..1

	public void sanitize() {
		if (preset == null || preset == Preset.OFF) preset = Preset.HIGH;
		if (look == null) look = Look.NEUTRAL;
		if (mood == null) mood = Look.NEUTRAL;
		if (shadows == null) shadows = Shadows.HIGH;
		if (detail == null) detail = Detail.HIGH;
		if (version < VERSION) {
			// written by the old shaders: their quality level and look carry over, single values do not
			version = VERSION;
			boolean on = enabled;
			apply(preset == Preset.CUSTOM ? Preset.HIGH : preset);
			applyLook(look == Look.CUSTOM ? Look.NEUTRAL : look);
			enabled = on;
		}
		sunLight = clamp(sunLight, 0.4, 1.8);
		skyLight = clamp(skyLight, 0.4, 1.8);
		lampLight = clamp(lampLight, 0.3, 2);
		caveLight = clamp(caveLight, 0, 4);
		shadowDistance = clamp(shadowDistance, 48, 256);
		shadowSoftness = clamp(shadowSoftness, 0, 1);
		corners = clamp(corners, 0, 1);
		cloudCover = clamp(cloudCover, 0, 1);
		cloudHeight = clamp(cloudHeight, 160, 400);
		haze = clamp(haze, 0, 3);
		beams = clamp(beams, 0, 2);
		waves = clamp(waves, 0, 2);
		clarity = clamp(clarity, 0, 1);
		windLeaves = clamp(windLeaves, 0, 2);
		windPlants = clamp(windPlants, 0, 2);
		sharpness = clamp(sharpness, 0, 1);
		glow = clamp(glow, 0, 2);
		exposure = clamp(exposure, -2, 2);
		adaptation = clamp(adaptation, 0, 1);
		contrast = clamp(contrast, 0.7, 1.4);
		saturation = clamp(saturation, 0, 1.6);
		warmth = clamp(warmth, -1, 1);
		shadowHue = clamp(shadowHue, 0, 360);
		shadowTone = clamp(shadowTone, 0, 1);
		highlightHue = clamp(highlightHue, 0, 360);
		highlightTone = clamp(highlightTone, 0, 1);
		vignette = clamp(vignette, 0, 1);
		grain = clamp(grain, 0, 1);
	}

	private static double clamp(double v, double lo, double hi) {
		return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
	}

	/** Quality level: which effects run and how fine they are. Light and colours stay as they are. */
	public void apply(Preset p) {
		if (p == Preset.OFF) {
			enabled = false;
			return;
		}
		preset = p;
		enabled = true;
		if (p == Preset.CUSTOM) return;
		int q = p.ordinal() - Preset.LOW.ordinal(); // 0 low .. 3 ultra
		shadows = Shadows.values()[q + 1];
		shadowDistance = new double[]{64, 112, 160, 224}[q];
		detail = Detail.values()[q];
		entityShadows = q >= 1;
		ownShadow = q >= 1;
		corners = q >= 1 ? 1.0 : 0.0;
		clouds = q >= 1;
		beams = q >= 1 ? 1.0 : 0.0;
		mirror = q >= 1;
		coloredLight = true;
		handLight = true;
		wetGround = q >= 1;
		smoothEdges = q >= 1;
	}

	/** Colours only; effects and quality stay as they are. */
	public void applyLook(Look l) {
		look = l;
		if (l == Look.CUSTOM) return;
		mood = l;
		exposure = 0;
		contrast = 1.0;
		saturation = 1.04;
		warmth = 0;
		shadowTone = highlightTone = 0;
		vignette = 0.12;
		grain = 0;
		switch (l) {
			case WARM -> {
				warmth = 0.45;
				highlightHue = 35;
				highlightTone = 0.12;
			}
			case COLD -> {
				warmth = -0.45;
				shadowHue = 215;
				shadowTone = 0.18;
				saturation = 0.96;
			}
			case CINEMATIC -> {
				contrast = 1.1;
				saturation = 0.92;
				shadowHue = 195;
				shadowTone = 0.24;
				highlightHue = 34;
				highlightTone = 0.16;
				vignette = 0.3;
				grain = 0.1;
			}
			case VIVID -> {
				contrast = 1.06;
				saturation = 1.28;
			}
			case NOIR -> {
				contrast = 1.22;
				saturation = 0;
				vignette = 0.4;
				grain = 0.25;
			}
			case NOON -> {
				contrast = 1.05;
				saturation = 1.14;
				shadowHue = 278;
				shadowTone = 0.24;
				vignette = 0.06;
			}
			case SUMMER -> {
				contrast = 1.06;
				saturation = 1.26;
				highlightHue = 48;
				highlightTone = 0.08;
				vignette = 0;
			}
			case NEON -> {
				contrast = 1.1;
				saturation = 1.2;
				shadowHue = 232;
				shadowTone = 0.34;
				highlightHue = 318;
				highlightTone = 0.2;
				vignette = 0.28;
			}
			case CODE -> {
				contrast = 1.12;
				saturation = 0.84;
				shadowHue = 135;
				shadowTone = 0.3;
				vignette = 0.3;
			}
			case DUNE -> {
				contrast = 1.04;
				saturation = 0.9;
				highlightHue = 34;
				highlightTone = 0.16;
				vignette = 0.16;
			}
			case BLOOD -> {
				contrast = 1.14;
				saturation = 1.06;
				vignette = 0.32;
			}
			case DEEP -> {
				contrast = 1.06;
				saturation = 1.1;
				vignette = 0.24;
			}
			case STONE -> {
				contrast = 1.04;
				saturation = 1.2;
				warmth = 0.12;
				highlightHue = 68;
				highlightTone = 0.12;
			}
			case OTHER -> {
				contrast = 0.95;
				saturation = 1.08;
				warmth = 0.14;
				shadowHue = 252;
				shadowTone = 0.18;
				highlightHue = 42;
				highlightTone = 0.14;
				vignette = 0.05;
			}
			case FILM -> {
				contrast = 0.94;
				saturation = 0.78;
				shadowHue = 195;
				shadowTone = 0.12;
				vignette = 0.5;
				grain = 0.5;
			}
			case NIGHTCAM -> {
				contrast = 1.08;
				vignette = 0.55;
				grain = 0.8;
			}
			default -> {
			}
		}
	}

	/** Changes whenever {@link #defines} does. */
	int compileKey() {
		return shadows.ordinal() | detail.ordinal() << 3 | (mirror ? 32 : 0) | (clouds ? 64 : 0) | (corners > 0 ? 128 : 0) | (wetGround ? 256 : 0);
	}

	/** Everything that is fixed when a shader is compiled; other values can change from frame to frame. */
	public String defines() {
		StringBuilder b = new StringBuilder(256);
		define(b, "NITRO_SHADOW_TAPS", shadows.taps);
		define(b, "NITRO_SHADOW_SEARCH", shadows.search);
		define(b, "NITRO_CLOUD_STEPS", detail.clouds);
		define(b, "NITRO_MIRROR_STEPS", mirror ? detail.mirror : 0);
		define(b, "NITRO_SHAFT_STEPS", detail.beams);
		define(b, "NITRO_CORNER_TAPS", detail.corners);
		if (clouds) b.append("#define NITRO_CLOUDS\n");
		if (corners > 0) b.append("#define NITRO_CORNERS\n");
		if (wetGround) b.append("#define NITRO_WET\n");
		return b.toString();
	}

	private static void define(StringBuilder b, String name, int value) {
		b.append(String.format(Locale.ROOT, "#define %s %d\n", name, value));
	}
}
