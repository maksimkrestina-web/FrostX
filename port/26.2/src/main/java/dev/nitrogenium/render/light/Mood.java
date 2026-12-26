package dev.nitrogenium.render.light;

import dev.nitrogenium.render.light.LightSettings.Look;

import java.util.EnumMap;

/**
 * What a style does beyond the sliders: the colour of its sky by day, at dusk and by night, of the sun, the moon and the
 * shade, and a colour everything leans to. {@link #at} mixes what belongs to the hour and the depth.
 */
final class Mood {
	private static final float[] PLAIN = {1, 1, 1, 1, 1, 1, 1, 0};

	/** Sky: above rgb, at the horizon rgb, brightness, how much of it. */
	private float[] day = PLAIN, dusk = PLAIN, night = PLAIN;
	private float[] sun = {1, 1, 1}, moon = {1, 1, 1}, shade = {1, 1, 1}, darkShade = {1, 1, 1}, mono = {1, 1, 1, 0};
	/** Factors for haze, glow and lamps; more clouds; wet ground at night; lines of a screen; how much brighter the dark is made. */
	private float haze = 1, glow = 1, lamps = 1, cover, wet, scan, gain;

	private static final EnumMap<Look, Mood> ALL = new EnumMap<>(Look.class);

	static {
		style(Look.NOON).day(1.00f, 0.61f, 0.03f, 1.00f, 0.84f, 0.38f, 3.10f, 0.98f).dusk(0.80f, 0.36f, 0.52f, 1.00f, 0.60f, 0.28f, 1.15f, 0.80f)
				.night(0.26f, 0.14f, 0.55f, 0.55f, 0.26f, 0.60f, 1.30f, 0.60f).sun(1.05f, 1.00f, 0.88f).shade(1.02f, 0.86f, 1.16f).rest(0.9f, 1.1f, 1.0f, 0.02f, 0f, 0f, 0f);
		style(Look.SUMMER).day(0.03f, 0.22f, 1.00f, 0.36f, 0.68f, 1.00f, 1.10f, 0.80f).dusk(0.36f, 0.24f, 0.80f, 1.00f, 0.48f, 0.42f, 1.10f, 0.65f)
				.night(0.05f, 0.12f, 0.55f, 0.12f, 0.32f, 0.75f, 1.60f, 0.65f).sun(1.06f, 1.02f, 0.94f).shade(0.90f, 0.99f, 1.12f).rest(0.6f, 1.15f, 1.05f, 0.09f, 0f, 0f, 0f);
		style(Look.NEON).day(0.34f, 0.44f, 0.85f, 0.78f, 0.60f, 0.88f, 0.90f, 0.50f).dusk(0.24f, 0.10f, 0.75f, 1.00f, 0.20f, 0.65f, 1.20f, 0.88f)
				.night(0.05f, 0.06f, 0.55f, 0.95f, 0.12f, 0.78f, 1.50f, 0.95f).moon(0.75f, 0.85f, 1.35f).shade(0.95f, 0.95f, 1.12f).dark(0.95f, 0.75f, 1.40f).rest(1.2f, 1.7f, 1.5f, 0.06f, 0.85f, 0f, 0f);
		style(Look.CODE).day(0.22f, 0.52f, 0.34f, 0.52f, 0.85f, 0.56f, 0.90f, 0.62f).dusk(0.20f, 0.45f, 0.28f, 0.70f, 0.80f, 0.40f, 0.95f, 0.65f)
				.night(0.05f, 0.45f, 0.18f, 0.10f, 0.70f, 0.28f, 1.50f, 0.80f).moon(0.6f, 1.25f, 0.75f).shade(0.88f, 1.08f, 0.94f).mono(0.40f, 1.18f, 0.55f, 0.34f).rest(1.2f, 1.1f, 1.0f, 0.05f, 0f, 0f, 0f);
		style(Look.DUNE).day(0.95f, 0.46f, 0.15f, 1.00f, 0.66f, 0.30f, 1.55f, 0.95f).dusk(0.62f, 0.28f, 0.18f, 1.00f, 0.42f, 0.14f, 1.10f, 0.92f)
				.night(0.10f, 0.14f, 0.34f, 0.34f, 0.27f, 0.34f, 1.20f, 0.60f).sun(1.08f, 0.98f, 0.82f).shade(1.06f, 0.98f, 0.92f).rest(2.4f, 1.15f, 1.0f, -0.35f, 0f, 0f, 0f);
		style(Look.BLOOD).day(0.60f, 0.62f, 0.85f, 1.00f, 0.74f, 0.70f, 0.90f, 0.40f).dusk(0.55f, 0.12f, 0.16f, 1.00f, 0.20f, 0.08f, 1.10f, 0.90f)
				.night(0.75f, 0.02f, 0.02f, 1.00f, 0.07f, 0.03f, 1.35f, 1.00f).moon(1.90f, 0.20f, 0.10f).dark(1.60f, 0.50f, 0.42f).rest(1.3f, 1.35f, 1.0f, -0.05f, 0f, 0f, 0f);
		style(Look.DEEP).shade(1.00f, 1.00f, 1.00f).rest(1.0f, 1.2f, 1.1f, 0f, 0f, 0f, 0f);
		style(Look.STONE).day(0.08f, 0.32f, 0.95f, 0.50f, 0.84f, 0.98f, 1.10f, 0.60f).dusk(0.42f, 0.36f, 0.72f, 1.00f, 0.66f, 0.36f, 1.10f, 0.50f)
				.night(0.05f, 0.18f, 0.40f, 0.14f, 0.45f, 0.42f, 1.50f, 0.55f).sun(1.06f, 1.02f, 0.90f).shade(0.94f, 1.06f, 0.94f).rest(0.75f, 1.05f, 1.0f, -0.02f, 0f, 0f, 0f);
		style(Look.OTHER).day(0.24f, 0.48f, 1.00f, 1.00f, 0.74f, 0.66f, 1.40f, 0.85f).dusk(0.62f, 0.48f, 0.82f, 1.00f, 0.70f, 0.38f, 1.25f, 0.80f)
				.night(0.18f, 0.18f, 0.58f, 0.44f, 0.36f, 0.70f, 1.70f, 0.60f).sun(1.05f, 1.00f, 0.90f).shade(1.02f, 0.98f, 1.06f).rest(1.35f, 1.55f, 1.1f, 0.05f, 0f, 0f, 0f);
		style(Look.FILM).mono(1.32f, 0.97f, 0.48f, 0.58f).rest(1.2f, 1.2f, 1.0f, 0f, 0f, 0f, 0f);
		style(Look.NIGHTCAM).mono(0.30f, 1.20f, 0.42f, 1.00f).rest(1.0f, 1.3f, 0.8f, 0f, 0f, 0.30f, 1.70f);
	}

	private static Mood style(Look l) {
		Mood m = new Mood();
		ALL.put(l, m);
		return m;
	}

	private Mood day(float... v) {
		day = v;
		return this;
	}

	private Mood dusk(float... v) {
		dusk = v;
		return this;
	}

	private Mood night(float... v) {
		night = v;
		return this;
	}

	private Mood sun(float... v) {
		sun = v;
		return this;
	}

	private Mood moon(float... v) {
		moon = v;
		return this;
	}

	/** By day; by night as well if nothing else is said. */
	private Mood shade(float... v) {
		shade = darkShade = v;
		return this;
	}

	private Mood dark(float... v) {
		darkShade = v;
		return this;
	}

	private Mood mono(float... v) {
		mono = v;
		return this;
	}

	private void rest(float haze, float glow, float lamps, float cover, float wet, float scan, float gain) {
		this.haze = haze;
		this.glow = glow;
		this.lamps = lamps;
		this.cover = cover;
		this.wet = wet;
		this.scan = scan;
		this.gain = gain;
	}

	// ---------------------------------------------------------------- the mood of a frame

	/** What the shaders get. */
	static final class Now {
		final float[] top = new float[4], low = new float[4], sun = {1, 1, 1}, moon = {1, 1, 1}, shade = {1, 1, 1}, mono = {1, 1, 1, 0};
		float haze = 1, glow = 1, lamps = 1, cover, wet, scan, exposure = 1;
	}

	private static final Now NOW = new Now();
	private static final Mood NONE = new Mood();
	/** Colours of the deep, from the light above to the bottom: height, rgb, how much of it. */
	private static final float[][] DEPTHS = {{70, 1.05f, 1.02f, 0.80f, 0.10f}, {40, 0.60f, 1.14f, 0.90f, 0.34f}, {10, 0.26f, 1.02f, 1.75f, 0.56f}, {-25, 0.34f, 0.72f, 2.60f, 0.64f}, {-60, 0.95f, 0.50f, 2.90f, 0.70f}};

	/**
	 * @param up height of the sun, -1 to 1; @param y of the camera; @param eyeSky light of the sky at the eye, 0 to 1; @param dimension as in {@link SkyState}
	 */
	static Now at(Look look, float up, float rain, float y, float eyeSky, int dimension) {
		Mood m = look == null ? NONE : ALL.getOrDefault(look, NONE);
		Now n = NOW;
		float dark = 1f - SkyState.smooth(-0.16f, 0.05f, up), low = 1f - SkyState.smooth(0.06f, 0.40f, Math.abs(up));
		float[] a = new float[8];
		for (int i = 0; i < 8; i++) {
			float light = m.day[i] + (m.dusk[i] - m.day[i]) * low;
			a[i] = light + (m.night[i] - light) * dark;
		}
		float much = a[7] * (1f - 0.45f * rain);
		paint(n.top, a[0], a[1], a[2], a[6], much);
		paint(n.low, a[3], a[4], a[5], a[6], much);
		for (int i = 0; i < 3; i++) {
			n.sun[i] = m.sun[i];
			n.moon[i] = m.moon[i];
			n.shade[i] = m.shade[i] + (m.darkShade[i] - m.shade[i]) * dark;
		}
		System.arraycopy(m.mono, 0, n.mono, 0, 4);
		if (look == Look.DEEP) deep(n.mono, dimension == 0 ? y : dimension == 2 ? 10f : -40f);
		n.haze = m.haze;
		n.glow = m.glow;
		n.lamps = m.lamps;
		n.cover = m.cover;
		n.wet = m.wet * dark * (dimension == 0 ? 1f : 0f);
		n.scan = m.scan;
		float hidden = dimension == 0 ? Math.max(dark, 1f - eyeSky) : 0.7f;
		n.exposure = 1f + m.gain * hidden;
		return n;
	}

	/** A colour that changes no brightness by itself. */
	private static void paint(float[] to, float r, float g, float b, float bright, float much) {
		float k = bright / Math.max(0.02f, 0.2126f * r + 0.7152f * g + 0.0722f * b);
		to[0] = r * k;
		to[1] = g * k;
		to[2] = b * k;
		to[3] = much;
	}

	private static void deep(float[] to, float y) {
		int i = 0;
		while (i < DEPTHS.length - 2 && y < DEPTHS[i + 1][0]) i++;
		float[] a = DEPTHS[i], b = DEPTHS[i + 1];
		float t = Math.max(0f, Math.min(1f, (a[0] - y) / (a[0] - b[0])));
		for (int k = 0; k < 4; k++) to[k] = a[k + 1] + (b[k + 1] - a[k + 1]) * t;
	}
}
