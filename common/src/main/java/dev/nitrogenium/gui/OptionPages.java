package dev.nitrogenium.gui;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.DrawBackend;
import dev.nitrogenium.config.NitrogeniumConfig.HudPosition;
import dev.nitrogenium.config.NitrogeniumConfig.UpscaleFilter;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.cpu.threading.ThreadBudget;
import dev.nitrogenium.gui.option.ActionOption;
import dev.nitrogenium.gui.option.BooleanOption;
import dev.nitrogenium.gui.option.ChoiceOption;
import dev.nitrogenium.gui.option.CycleOption;
import dev.nitrogenium.gui.option.SectionOption;
import dev.nitrogenium.gui.option.Impact;
import dev.nitrogenium.gui.option.Impact.Level;
import dev.nitrogenium.gui.option.Impact.Target;
import dev.nitrogenium.gui.option.NitrogeniumOption;
import dev.nitrogenium.gui.option.OptionControl;
import dev.nitrogenium.gui.option.SliderOption;
import dev.nitrogenium.gui.option.VanillaOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

/** Contents of the tabs of {@link NitrogeniumOptionsScreen}. */
public final class OptionPages {
	public enum Tab {
		/** The few settings most players need; the other pages hold everything. */
		SIMPLE, GENERAL, UTILITIES, HUD, SHADERS, TERRAIN, GPU, CULLING, GOVERNOR;

		public Component title() {
			return Component.translatable("nitrogenium.tab." + name().toLowerCase(Locale.ROOT));
		}
	}

	private OptionPages() {
	}

	/** The config the option getters and setters use: the live one, or the defaults while a default is read. */
	private static NitrogeniumConfig cfg() {
		return dev.nitrogenium.gui.option.ConfigView.get();
	}

	/** Empty in normal mode; in companion mode says Sodium draws the world. */
	private static Component sodiumStatus() {
		return dev.nitrogenium.compat.Compat.SODIUM
				? Component.translatable("nitrogenium.status.sodium_terrain").withStyle(net.minecraft.ChatFormatting.GOLD)
				: Component.empty();
	}

	private static Component percent(double v) {
		return Component.literal(Math.round(v * 100.0) + "%");
	}

	private static Component enumText(Enum<?> e) {
		return Component.translatable("nitrogenium.value." + e.name().toLowerCase(Locale.ROOT));
	}

	public static List<OptionControl> entries(Tab tab) {
		List<OptionControl> list = baseEntries(tab);
		if (tab == Tab.GENERAL && dev.nitrogenium.compat.Compat.IRIS) {
			List<OptionControl> withShaders = new java.util.ArrayList<>();
			withShaders.add(new ActionOption("shader_packs", OptionPages::openShaderPacks, Impact.of(Level.HIGH, Target.GPU, Level.NONE))
					.withStatus(() -> Component.translatable(dev.nitrogenium.compat.Compat.shadersActive()
							? "nitrogenium.status.shaders_on" : "nitrogenium.status.shaders_off")));
			withShaders.addAll(list);
			return withShaders;
		}
		return list;
	}

	/** Opens Iris's shader pack picker; reflection keeps Iris optional. */
	private static void openShaderPacks() {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		try {
			Class<?> cls = Class.forName("net.irisshaders.iris.gui.screen.ShaderPackScreen");
			mc.setScreen((net.minecraft.client.gui.screens.Screen) cls
					.getConstructor(net.minecraft.client.gui.screens.Screen.class).newInstance(mc.screen));
		} catch (Throwable t) {
			dev.nitrogenium.Nitrogenium.LOGGER.warn("[Nitrogenium] Could not open the Iris shader pack screen", t);
		}
	}


	// ---------------------------------------------------------------- built-in shaders

	private static dev.nitrogenium.render.post.ShaderSettings sh() {
		return cfg().shaders;
	}

	private static final Impact FREE = Impact.of(Level.NONE, Target.NONE, Level.NONE);

	private static final java.util.Set<String> LOOK_KEYS = java.util.Set.of("shader_tonemap", "shader_exposure", "shader_white_point",
			"shader_brightness", "shader_contrast", "shader_saturation", "shader_vibrance", "shader_gamma", "shader_temperature", "shader_tint",
			"shader_shadow_hue", "shader_shadow_tone", "shader_highlight_hue", "shader_highlight_tone", "shader_vignette",
			"shader_vignette_radius", "shader_vignette_softness", "shader_aberration", "shader_grain", "shader_outline",
			"shader_outline_thickness", "shader_water_tint_hue", "shader_water_tint");

	/** A manual change turns the quality level (or the colour look) into "Custom". */
	private static void touched(String key) {
		if (LOOK_KEYS.contains(key)) sh().look = dev.nitrogenium.render.post.ShaderSettings.Look.CUSTOM;
		else sh().preset = dev.nitrogenium.render.post.ShaderSettings.Preset.CUSTOM;
	}

	private static void touched() {
		sh().preset = dev.nitrogenium.render.post.ShaderSettings.Preset.CUSTOM;
	}

	private static SliderOption sl(String key, double min, double max, double step, java.util.function.DoubleFunction<Component> fmt,
			java.util.function.Supplier<Double> get, java.util.function.Consumer<Double> set) {
		return new SliderOption(key, min, max, step, fmt, get, v -> {
			set.accept(v);
			touched(key);
		}, FREE);
	}

	private static BooleanOption tg(String key, java.util.function.Supplier<Boolean> get, java.util.function.Consumer<Boolean> set) {
		return new BooleanOption(key, get, v -> {
			set.accept(v);
			touched(key);
		}, FREE);
	}

	private static Component signed(double v) {
		long p = Math.round(v * 100);
		return Component.literal((p > 0 ? "+" : "") + p + "%");
	}

	private static Component stops(double v) {
		return Component.literal(String.format(Locale.ROOT, "%+.1f EV", v));
	}

	private static Component decimal(double v) {
		return Component.literal(String.format(Locale.ROOT, "%.2f", v));
	}

	private static Component times(double v) {
		return Component.literal(String.format(Locale.ROOT, "×%.2f", v));
	}

	private static Component hue(double v) {
		String[] names = {"red", "orange", "yellow", "green", "cyan", "blue", "purple", "pink"};
		int[] edges = {15, 45, 70, 160, 195, 255, 290, 340};
		String n = "red";
		for (int i = 0; i < edges.length; i++) {
			if (v < edges[i]) {
				n = names[i];
				break;
			}
		}
		return Component.translatable("nitrogenium.hue." + n).append(" " + Math.round(v) + "°");
	}

	private static Component shaderEnum(Enum<?> e) {
		return Component.translatable("nitrogenium.shader." + e.getDeclaringClass().getSimpleName().toLowerCase(Locale.ROOT)
				+ "." + e.name().toLowerCase(Locale.ROOT));
	}

	private static Component shadowStatus() {
		String fail = dev.nitrogenium.render.region.ShadowRenderer.failure();
		if (fail != null) return Component.translatable("nitrogenium.status.shader_failed", fail).withStyle(net.minecraft.ChatFormatting.RED);
		if (!dev.nitrogenium.render.region.RegionRenderer.enabled()) {
			return Component.translatable("nitrogenium.status.shadows_need_regions").withStyle(net.minecraft.ChatFormatting.GOLD);
		}
		return Component.empty();
	}

	private static Component shaderStatus() {
		String fail = dev.nitrogenium.render.post.PostProcessor.failure();
		if (fail != null) return Component.translatable("nitrogenium.status.shader_failed", fail).withStyle(net.minecraft.ChatFormatting.RED);
		if (dev.nitrogenium.compat.Compat.shadersActive()) return Component.translatable("nitrogenium.status.shader_iris").withStyle(net.minecraft.ChatFormatting.GOLD);
		if (dev.nitrogenium.render.post.PostProcessor.active()) {
			return Component.translatable("nitrogenium.status.shader_cost",
					String.format(Locale.ROOT, "%.2f", dev.nitrogenium.render.post.PostProcessor.lastPassMs())).withStyle(net.minecraft.ChatFormatting.AQUA);
		}
		return Component.empty();
	}

	private static List<OptionControl> shaderEntries() {
		List<dev.nitrogenium.render.post.ShaderSettings.Preset> presets = new java.util.ArrayList<>(
				Arrays.asList(dev.nitrogenium.render.post.ShaderSettings.Preset.values()));
		presets.remove(dev.nitrogenium.render.post.ShaderSettings.Preset.OFF);
		return List.of(
				new ChoiceOption<>("shader_quality", Arrays.asList(dev.nitrogenium.render.post.ShaderSettings.Preset.OFF,
						dev.nitrogenium.render.post.ShaderSettings.Preset.LOW, dev.nitrogenium.render.post.ShaderSettings.Preset.MEDIUM,
						dev.nitrogenium.render.post.ShaderSettings.Preset.HIGH, dev.nitrogenium.render.post.ShaderSettings.Preset.ULTRA),
						OptionPages::shaderEnum,
						() -> !sh().enabled ? dev.nitrogenium.render.post.ShaderSettings.Preset.OFF : sh().preset,
						v -> {
							if (v == dev.nitrogenium.render.post.ShaderSettings.Preset.OFF) {
								sh().enabled = false;
							} else {
								sh().apply(v);
								sh().enabled = true;
								dev.nitrogenium.render.post.PostProcessor.resetFailure();
							}
						}, FREE, () -> Component.translatable("nitrogenium.shader.preset.custom")).withStatus(OptionPages::shaderStatus),
				new CycleOption<>("shader_look", Arrays.asList(dev.nitrogenium.render.post.ShaderSettings.Look.values()), OptionPages::shaderEnum,
						() -> sh().look, v -> sh().applyLook(v), FREE),
				new BooleanOption("shader_auto_reduce", () -> sh().autoReduce, v -> sh().autoReduce = v, FREE),

				new SectionOption("shader_light", true),
				sl("shader_sun_lighting", 0, 1, 0.05, OptionPages::percent, () -> sh().sunLighting, v -> sh().sunLighting = v)
						.withStatus(OptionPages::sodiumStatus),
				sl("shader_torch_warmth", 0, 1, 0.05, OptionPages::percent, () -> sh().torchWarmth, v -> sh().torchWarmth = v)
						.withStatus(OptionPages::sodiumStatus),
				tg("shader_colored_light", () -> sh().coloredLight, v -> sh().coloredLight = v),
				new SectionOption("shader_shadows", true),
				new BooleanOption("shader_shadows", () -> sh().shadows, v -> {
					sh().shadows = v;
					touched();
				}, FREE).withStatus(OptionPages::shadowStatus),
				sl("shader_shadow_strength", 0, 1, 0.05, OptionPages::percent, () -> sh().shadowStrength, v -> sh().shadowStrength = v),
				sl("shader_shadow_distance", 24, 160, 8, v -> Component.translatable("nitrogenium.unit.blocks", (int) Math.round(v)),
						() -> sh().shadowDistance, v -> sh().shadowDistance = v),
				new CycleOption<>("shader_shadow_resolution", Arrays.asList(dev.nitrogenium.render.post.ShaderSettings.ShadowRes.values()),
						r -> Component.literal(r.size + "×" + r.size), () -> sh().shadowResolution, v -> {
							sh().shadowResolution = v;
							touched();
						}, FREE),
				sl("shader_shadow_softness", 0, 1, 0.05, OptionPages::percent, () -> sh().shadowSoftness, v -> sh().shadowSoftness = v),
				SliderOption.ofInt("shader_shadow_interval", 1, 4, 1, v -> Math.round(v) <= 1 ? Component.translatable("nitrogenium.value.every_frame")
								: Component.translatable("nitrogenium.value.every_frames", (int) Math.round(v)),
						() -> sh().shadowInterval, v -> {
							sh().shadowInterval = v;
							touched();
						}, FREE),
				tg("shader_shadow_leaves", () -> sh().shadowLeaves, v -> sh().shadowLeaves = v),
				tg("shader_entity_shadows", () -> sh().entityShadows, v -> sh().entityShadows = v),
				tg("shader_own_shadow", () -> sh().ownShadow, v -> sh().ownShadow = v),
				tg("shader_volumetric", () -> sh().volumetricLight, v -> sh().volumetricLight = v),
				sl("shader_volumetric_strength", 0, 2, 0.05, OptionPages::percent, () -> sh().volumetricStrength, v -> sh().volumetricStrength = v),
				SliderOption.ofInt("shader_volumetric_steps", 8, 32, 2, v -> Component.literal(Integer.toString((int) Math.round(v))),
						() -> sh().volumetricSteps, v -> {
							sh().volumetricSteps = v;
							touched();
						}, FREE),

				new SectionOption("shader_color", true),
				new CycleOption<>("shader_tonemap", Arrays.asList(dev.nitrogenium.render.post.ShaderSettings.Tonemap.values()), OptionPages::shaderEnum,
						() -> sh().tonemap, v -> {
							sh().tonemap = v;
							touched("shader_tonemap");
						}, FREE),
				sl("shader_exposure", -2, 2, 0.1, OptionPages::stops, () -> sh().exposure, v -> sh().exposure = v),
				sl("shader_white_point", 1, 4, 0.1, OptionPages::decimal, () -> sh().whitePoint, v -> sh().whitePoint = v),
				sl("shader_brightness", -0.3, 0.3, 0.01, OptionPages::signed, () -> sh().brightness, v -> sh().brightness = v),
				sl("shader_contrast", 0.5, 1.6, 0.01, OptionPages::times, () -> sh().contrast, v -> sh().contrast = v),
				sl("shader_saturation", 0, 2, 0.05, OptionPages::percent, () -> sh().saturation, v -> sh().saturation = v),
				sl("shader_vibrance", -1, 1, 0.05, OptionPages::signed, () -> sh().vibrance, v -> sh().vibrance = v),
				sl("shader_gamma", 0.6, 1.6, 0.02, OptionPages::decimal, () -> sh().gamma, v -> sh().gamma = v),
				sl("shader_temperature", -1, 1, 0.05, OptionPages::signed, () -> sh().temperature, v -> sh().temperature = v),
				sl("shader_tint", -1, 1, 0.05, OptionPages::signed, () -> sh().tint, v -> sh().tint = v),
				sl("shader_shadow_hue", 0, 360, 5, OptionPages::hue, () -> sh().shadowHue, v -> sh().shadowHue = v),
				sl("shader_shadow_tone", 0, 1, 0.05, OptionPages::percent, () -> sh().shadowTone, v -> sh().shadowTone = v),
				sl("shader_highlight_hue", 0, 360, 5, OptionPages::hue, () -> sh().highlightHue, v -> sh().highlightHue = v),
				sl("shader_highlight_tone", 0, 1, 0.05, OptionPages::percent, () -> sh().highlightTone, v -> sh().highlightTone = v),

				new SectionOption("shader_bloom", true),
				tg("shader_bloom", () -> sh().bloom, v -> sh().bloom = v),
				sl("shader_bloom_intensity", 0, 2, 0.05, OptionPages::percent, () -> sh().bloomIntensity, v -> sh().bloomIntensity = v),
				sl("shader_bloom_threshold", 0, 1, 0.05, OptionPages::percent, () -> sh().bloomThreshold, v -> sh().bloomThreshold = v),
				sl("shader_bloom_softness", 0, 1, 0.05, OptionPages::percent, () -> sh().bloomSoftness, v -> sh().bloomSoftness = v),
				SliderOption.ofInt("shader_bloom_radius", 2, 7, 1, v -> Component.literal(Integer.toString((int) Math.round(v))),
						() -> sh().bloomRadius, v -> {
							sh().bloomRadius = v;
							touched();
						}, FREE),

				new SectionOption("shader_fog", true),
				tg("shader_fog", () -> sh().fog, v -> sh().fog = v),
				sl("shader_fog_density", 0, 1, 0.05, OptionPages::percent, () -> sh().fogDensity, v -> sh().fogDensity = v),
				sl("shader_fog_start", 0, 1, 0.05, OptionPages::percent, () -> sh().fogStart, v -> sh().fogStart = v),
				sl("shader_fog_height", 0, 1, 0.05, OptionPages::percent, () -> sh().fogHeight, v -> sh().fogHeight = v),
				sl("shader_fog_sky", 0, 1, 0.05, OptionPages::percent, () -> sh().fogSky, v -> sh().fogSky = v),
				new CycleOption<>("shader_fog_color_mode", Arrays.asList(dev.nitrogenium.render.post.ShaderSettings.FogColorMode.values()), OptionPages::shaderEnum,
						() -> sh().fogColorMode, v -> {
							sh().fogColorMode = v;
							touched();
						}, FREE),
				sl("shader_fog_hue", 0, 360, 5, OptionPages::hue, () -> sh().fogHue, v -> sh().fogHue = v),
				sl("shader_fog_saturation", 0, 1, 0.05, OptionPages::percent, () -> sh().fogSaturation, v -> sh().fogSaturation = v),
				sl("shader_fog_brightness", 0, 1, 0.05, OptionPages::percent, () -> sh().fogBrightness, v -> sh().fogBrightness = v),

				new SectionOption("shader_plants", true),
				((NitrogeniumOption<Boolean>) tg("shader_waving", () -> sh().waving, v -> sh().waving = v)).withStatus(OptionPages::sodiumStatus),
				sl("shader_waving_leaves", 0, 1, 0.05, OptionPages::percent, () -> sh().wavingLeaves, v -> sh().wavingLeaves = v),
				sl("shader_waving_plants", 0, 1, 0.05, OptionPages::percent, () -> sh().wavingPlants, v -> sh().wavingPlants = v),
				sl("shader_wind", 0.2, 3, 0.1, OptionPages::times, () -> sh().windSpeed, v -> sh().windSpeed = v),
				new SectionOption("shader_water", true),
				((NitrogeniumOption<Boolean>) tg("shader_water", () -> sh().water, v -> sh().water = v)).withStatus(OptionPages::sodiumStatus),
				sl("shader_water_waves", 0, 1, 0.05, OptionPages::percent, () -> sh().waterWaves, v -> sh().waterWaves = v),
				sl("shader_water_ripples", 0, 1, 0.05, OptionPages::percent, () -> sh().waterRipples, v -> sh().waterRipples = v),
				sl("shader_water_reflection", 0, 1, 0.05, OptionPages::percent, () -> sh().waterReflection, v -> sh().waterReflection = v),
				sl("shader_water_clarity", 0, 1, 0.05, OptionPages::percent, () -> sh().waterClarity, v -> sh().waterClarity = v),
				sl("shader_water_tint_hue", 0, 360, 5, OptionPages::hue, () -> sh().waterTintHue, v -> sh().waterTintHue = v),
				sl("shader_water_tint", 0, 1, 0.05, OptionPages::percent, () -> sh().waterTintStrength, v -> sh().waterTintStrength = v),

				tg("shader_reflections", () -> sh().reflections, v -> sh().reflections = v),
				sl("shader_reflection_strength", 0, 1, 0.05, OptionPages::percent, () -> sh().reflectionStrength, v -> sh().reflectionStrength = v),
				SliderOption.ofInt("shader_reflection_steps", 8, 48, 4, v -> Component.literal(Integer.toString((int) Math.round(v))),
						() -> sh().reflectionSteps, v -> {
							sh().reflectionSteps = v;
							touched();
						}, FREE),

				new SectionOption("shader_sky", true),
				tg("shader_sun_rays", () -> sh().sunRays, v -> sh().sunRays = v),
				sl("shader_sun_rays_intensity", 0, 2, 0.05, OptionPages::percent, () -> sh().sunRaysIntensity, v -> sh().sunRaysIntensity = v),
				sl("shader_sun_rays_length", 0.2, 1, 0.05, OptionPages::percent, () -> sh().sunRaysLength, v -> sh().sunRaysLength = v),
				sl("shader_sun_glow", 0, 1, 0.05, OptionPages::percent, () -> sh().sunGlow, v -> sh().sunGlow = v),
				sl("shader_sky", 0, 1, 0.05, OptionPages::percent, () -> sh().skyEnhance, v -> sh().skyEnhance = v),
				tg("shader_clouds", () -> sh().clouds, v -> sh().clouds = v),
				sl("shader_cloud_coverage", 0, 1, 0.05, OptionPages::percent, () -> sh().cloudCoverage, v -> sh().cloudCoverage = v),
				sl("shader_cloud_density", 0, 1, 0.05, OptionPages::percent, () -> sh().cloudDensity, v -> sh().cloudDensity = v),
				sl("shader_cloud_height", 96, 320, 8, v -> Component.literal("Y " + (int) Math.round(v)), () -> sh().cloudHeight, v -> sh().cloudHeight = v),
				sl("shader_cloud_thickness", 16, 160, 4, v -> Component.translatable("nitrogenium.unit.blocks", (int) Math.round(v)),
						() -> sh().cloudThickness, v -> sh().cloudThickness = v),
				sl("shader_cloud_speed", 0, 4, 0.1, OptionPages::times, () -> sh().cloudSpeed, v -> sh().cloudSpeed = v),
				SliderOption.ofInt("shader_cloud_steps", 8, 48, 2, v -> Component.literal(Integer.toString((int) Math.round(v))),
						() -> sh().cloudSteps, v -> {
							sh().cloudSteps = v;
							touched();
						}, FREE),

				new SectionOption("shader_camera", true),
				tg("shader_taa", () -> sh().taa, v -> sh().taa = v),
				sl("shader_taa_sharpness", 0, 1, 0.05, OptionPages::percent, () -> sh().taaSharpness, v -> sh().taaSharpness = v),
				sl("shader_vignette", 0, 1, 0.05, OptionPages::percent, () -> sh().vignette, v -> sh().vignette = v),
				sl("shader_vignette_radius", 0.2, 1.2, 0.05, OptionPages::decimal, () -> sh().vignetteRadius, v -> sh().vignetteRadius = v),
				sl("shader_vignette_softness", 0.05, 1, 0.05, OptionPages::decimal, () -> sh().vignetteSoftness, v -> sh().vignetteSoftness = v),
				sl("shader_sharpen", 0, 1, 0.05, OptionPages::percent, () -> sh().sharpen, v -> sh().sharpen = v),
				sl("shader_aberration", 0, 1, 0.05, OptionPages::percent, () -> sh().chromaticAberration, v -> sh().chromaticAberration = v),
				sl("shader_grain", 0, 1, 0.05, OptionPages::percent, () -> sh().filmGrain, v -> sh().filmGrain = v),
				sl("shader_outline", 0, 1, 0.05, OptionPages::percent, () -> sh().outline, v -> sh().outline = v),
				sl("shader_outline_thickness", 1, 3, 0.5, OptionPages::decimal, () -> sh().outlineThickness, v -> sh().outlineThickness = v));
	}

	/** What the short page shows, in this order; "#" starts a section. */
	private static final String[] SIMPLE_KEYS = {"perf_profile",
			"#simple_speed", "view_distance", "max_fps", "render_scale", "benchmark",
			"#simple_look", "shader_quality", "shader_shadows", "brightness", "fullbright",
			"#simple_panels", "telemetry_hud", "info_hud", "minimap", "hud_editor"};

	/** The same options as on the other pages, so a change here is a change there. */
	private static List<OptionControl> simpleEntries() {
		java.util.Map<String, OptionControl> all = new java.util.HashMap<>();
		for (Tab t : Tab.values()) {
			if (t == Tab.SIMPLE) continue;
			for (OptionControl o : entries(t)) {
				if (o instanceof NitrogeniumOption<?> n) all.putIfAbsent(n.key(), o);
				else if (o instanceof VanillaOption v) all.putIfAbsent(v.key(), o);
			}
		}
		List<OptionControl> out = new ArrayList<>();
		for (String key : SIMPLE_KEYS) {
			if (key.charAt(0) == '#') {
				out.add(new SectionOption(key.substring(1)));
				continue;
			}
			OptionControl o = all.get(key);
			if (o == null) throw new IllegalStateException("No option " + key);
			out.add(o);
		}
		return out;
	}

	private static List<OptionControl> baseEntries(Tab tab) {
		return switch (tab) {
			case SIMPLE -> simpleEntries();
			case SHADERS -> shaderEntries();
			case GENERAL -> List.of(
					new ChoiceOption<>("perf_profile", Arrays.asList(dev.nitrogenium.config.Preset.values()),
							pr -> Component.translatable(pr.translationKey()),
							() -> {
								for (dev.nitrogenium.config.Preset pr : dev.nitrogenium.config.Preset.values()) {
									if (pr.name().equals(cfg().lastPreset)) return pr;
								}
								return null;
							},
							pr -> pr.apply(cfg(), net.minecraft.client.Minecraft.getInstance().options),
							Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH), () -> Component.translatable("nitrogenium.value.custom_profile")),
					new SectionOption("view"),
					new VanillaOption("view_distance", Options::renderDistance, Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new VanillaOption("simulation_distance", Options::simulationDistance, Impact.of(Level.MEDIUM, Target.CPU, Level.MEDIUM)),
					new SectionOption("graphics"),
					new VanillaOption("brightness", Options::gamma, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new VanillaOption("biome_blend", Options::biomeBlendRadius, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)),
					new VanillaOption("chunk_fade", Options::chunkSectionFadeInTime, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("smooth_lighting", Options::ambientOcclusion, Impact.of(Level.LOW, Target.CPU, Level.LOW)),
					new VanillaOption("clouds", Options::cloudStatus, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new VanillaOption("cloud_distance", Options::cloudRange, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("particles", Options::particles, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.MEDIUM)),
					new VanillaOption("entity_shadows", Options::entityShadows, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new SectionOption("textures"),
					new VanillaOption("mipmaps", Options::mipmapLevels, Impact.of(Level.LOW, Target.MEMORY, Level.LOW)),
					new VanillaOption("texture_filtering", Options::textureFiltering, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new VanillaOption("anisotropy", Options::maxAnisotropyBit, Impact.of(Level.MEDIUM, Target.MEMORY, Level.MEDIUM)),
					new SectionOption("frames"),
					new VanillaOption("max_fps", Options::framerateLimit, Impact.of(Level.NONE, Target.NONE, Level.HIGH)),
					new VanillaOption("vsync", Options::enableVsync, Impact.of(Level.NONE, Target.NONE, Level.MEDIUM)));

			case UTILITIES -> List.of(
					new SectionOption("resolution"),
					new SliderOption("render_scale", 0.25, 1.0, 0.05, OptionPages::percent,
							() -> cfg().renderScale, v -> cfg().renderScale = v,
							Impact.of(Level.HIGH, Target.GPU, Level.HIGH))
							.withStatus(() -> dev.nitrogenium.compat.Compat.IRIS
									? Component.translatable("nitrogenium.status.iris_scale").withStyle(net.minecraft.ChatFormatting.GOLD)
									: Component.empty()),
					new CycleOption<>("upscale_filter", Arrays.asList(UpscaleFilter.values()), OptionPages::enumText,
							() -> cfg().upscaleFilter, v -> cfg().upscaleFilter = v,
							Impact.of(Level.NONE, Target.GPU, Level.NONE)),
					new SectionOption("zoom"),
					new SliderOption("zoom_level", 2.0, 20.0, 0.5,
							v -> Component.literal(String.format(Locale.ROOT, "%.1f\u00d7", v)),
							() -> cfg().zoomLevel, v -> cfg().zoomLevel = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_toggle", () -> cfg().zoomToggle, v -> cfg().zoomToggle = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_smooth", () -> cfg().zoomSmooth, v -> cfg().zoomSmooth = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_scroll", () -> cfg().zoomScroll, v -> cfg().zoomScroll = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_remember", () -> cfg().zoomRemember, v -> cfg().zoomRemember = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_reduce_sensitivity", () -> cfg().zoomReduceSensitivity,
							v -> cfg().zoomReduceSensitivity = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_hide_hand", () -> cfg().zoomHideHand, v -> cfg().zoomHideHand = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("camera"),
					new BooleanOption("freelook_toggle", () -> cfg().freelookToggle, v -> cfg().freelookToggle = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("fullbright", () -> cfg().fullbright, v -> cfg().fullbright = v, Impact.of(Level.NONE, Target.NONE, Level.NONE))
							.withStatus(() -> dev.nitrogenium.compat.Compat.shadersActive()
									? Component.translatable("nitrogenium.status.shader_light").withStyle(net.minecraft.ChatFormatting.GOLD)
									: Component.empty()),
					new SliderOption("fullbright_strength", 0.2, 1.0, 0.05, OptionPages::percent, () -> cfg().fullbrightStrength, v -> cfg().fullbrightStrength = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hide_weather", () -> cfg().hideWeather, v -> cfg().hideWeather = v,
							Impact.of(Level.LOW, Target.GPU, Level.NONE)),
					new BooleanOption("light_overlay", () -> cfg().lightOverlay, v -> cfg().lightOverlay = v, Impact.of(Level.LOW, Target.CPU, Level.LOW)),
					new BooleanOption("chunk_borders", () -> cfg().chunkBorders, v -> cfg().chunkBorders = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("inventory"),
					new BooleanOption("drag_move", () -> cfg().dragMove, v -> cfg().dragMove = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("sort_button", () -> cfg().sortButton, v -> cfg().sortButton = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("auto_refill", () -> cfg().autoRefill, v -> cfg().autoRefill = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("auto_tool", () -> cfg().autoTool, v -> cfg().autoTool = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("auto_tool_return", () -> cfg().autoToolReturn, v -> cfg().autoToolReturn = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("tool_guard", () -> cfg().toolGuard, v -> cfg().toolGuard = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					SliderOption.ofInt("tool_guard_uses", 1, 50, 1, v -> Component.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().toolGuardUses, v -> cfg().toolGuardUses = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("drop_guard", () -> cfg().dropGuard, v -> cfg().dropGuard = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("movement"),
					new BooleanOption("auto_sprint", () -> cfg().autoSprint, v -> cfg().autoSprint = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new VanillaOption("sprint_toggled", Options::toggleSprint, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new VanillaOption("sneak_toggled", Options::toggleCrouch, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("chat_net"),
					new BooleanOption("chat_copy", () -> cfg().chatCopy, v -> cfg().chatCopy = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("chat_timestamps", () -> cfg().chatTimestamps, v -> cfg().chatTimestamps = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("chat_mentions", () -> cfg().chatMentions, v -> cfg().chatMentions = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("auto_reconnect", () -> cfg().autoReconnect, v -> cfg().autoReconnect = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("screenshots_to_gallery", () -> cfg().screenshotsToGallery, v -> cfg().screenshotsToGallery = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new ActionOption("screenshot_gallery", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.setScreen(new dev.nitrogenium.util.shots.ScreenshotScreen(mc.screen)); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("map"),
					new BooleanOption("minimap", () -> cfg().minimap, v -> cfg().minimap = v, Impact.of(Level.LOW, Target.CPU, Level.LOW)),
					new BooleanOption("minimap_rotate", () -> cfg().minimapRotate, v -> cfg().minimapRotate = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new CycleOption<>("minimap_zoom", Arrays.asList(1, 2, 4), v -> Component.literal(v + "\u00d7"),
							() -> cfg().minimapZoom, v -> cfg().minimapZoom = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					SliderOption.ofInt("minimap_size", 64, 160, 8, v -> Component.literal((int) Math.round(v) + " px"),
							() -> cfg().minimapSize, v -> cfg().minimapSize = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("waypoints", () -> cfg().waypoints, v -> cfg().waypoints = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("death_waypoint", () -> cfg().deathWaypoint, v -> cfg().deathWaypoint = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("waypoints_linked", () -> cfg().waypointsLinked, v -> cfg().waypointsLinked = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new ActionOption("waypoint_list", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.setScreen(new dev.nitrogenium.util.map.WaypointScreen(mc.screen)); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("misc"),
					new BooleanOption("health_warnings", () -> cfg().healthWarnings, v -> cfg().healthWarnings = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("danger_alerts", () -> cfg().dangerAlerts, v -> cfg().dangerAlerts = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					SliderOption.ofInt("danger_health", 2, 16, 1, v -> Component.literal(String.format(Locale.ROOT, "%.1f \u2764", v / 2)),
							() -> cfg().dangerHealth, v -> cfg().dangerHealth = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("danger_sound", () -> cfg().dangerSound, v -> cfg().dangerSound = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("container_tooltip", () -> cfg().containerTooltip, v -> cfg().containerTooltip = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("ping_numbers", () -> cfg().pingNumbers, v -> cfg().pingNumbers = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("durability_warning", () -> cfg().durabilityWarning, v -> cfg().durabilityWarning = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("death_coordinates", () -> cfg().deathCoordinates, v -> cfg().deathCoordinates = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));

			case HUD -> List.of(
					new ActionOption("hud_editor", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.setScreen(new dev.nitrogenium.gui.hud.HudEditorScreen(mc.screen)); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SliderOption("hud_scale", 0.5, 1.5, 0.05, OptionPages::percent, () -> cfg().hudScale, v -> cfg().hudScale = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SliderOption("hud_opacity", 0.0, 1.0, 0.05, OptionPages::percent, () -> cfg().hudOpacity, v -> cfg().hudOpacity = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("perf_hud"),
					new BooleanOption("telemetry_hud", () -> cfg().telemetryHud,
							v -> cfg().telemetryHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new CycleOption<>("hud_position", Arrays.asList(HudPosition.values()), OptionPages::enumText,
							() -> cfg().hudPosition, v -> cfg().hudPosition = v,
							Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hud_show_fps", () -> cfg().hudShowFps, v -> cfg().hudShowFps = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hud_show_frame_line", () -> cfg().hudShowFrameLine, v -> cfg().hudShowFrameLine = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hud_show_graph", () -> cfg().hudShowGraph, v -> cfg().hudShowGraph = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hud_show_temperature", () -> cfg().hudShowTemperature, v -> cfg().hudShowTemperature = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hud_show_chunk_line", () -> cfg().hudShowChunkLine, v -> cfg().hudShowChunkLine = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("hud_show_diagnostics", () -> cfg().hudShowDiagnostics, v -> cfg().hudShowDiagnostics = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("info_hud"),
					new BooleanOption("info_hud", () -> cfg().infoHud, v -> cfg().infoHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_coords", () -> cfg().infoHudCoords, v -> cfg().infoHudCoords = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_nether", () -> cfg().infoHudNether, v -> cfg().infoHudNether = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_speed", () -> cfg().infoHudSpeed, v -> cfg().infoHudSpeed = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_facing", () -> cfg().infoHudFacing, v -> cfg().infoHudFacing = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_biome", () -> cfg().infoHudBiome, v -> cfg().infoHudBiome = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_light", () -> cfg().infoHudLight, v -> cfg().infoHudLight = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_fps", () -> cfg().infoHudFps, v -> cfg().infoHudFps = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_temperature", () -> cfg().infoHudTemperature, v -> cfg().infoHudTemperature = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_clock", () -> cfg().infoHudClock, v -> cfg().infoHudClock = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_time", () -> cfg().infoHudTime, v -> cfg().infoHudTime = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("extra_hud"),
					new BooleanOption("compass_bar", () -> cfg().compassBar, v -> cfg().compassBar = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("pickup_log", () -> cfg().pickupLog, v -> cfg().pickupLog = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("flight_hud", () -> cfg().flightHud, v -> cfg().flightHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("look_at_hud", () -> cfg().lookAtHud, v -> cfg().lookAtHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("durability_hud", () -> cfg().durabilityHud, v -> cfg().durabilityHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("effects_hud", () -> cfg().effectsHud, v -> cfg().effectsHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("food_info", () -> cfg().foodInfo, v -> cfg().foodInfo = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));

			case TERRAIN -> List.of(
					new SectionOption("renderer"),
					new CycleOption<>("draw_backend", Arrays.asList(DrawBackend.values()), OptionPages::enumText,
							() -> cfg().drawBackend, v -> {
								if (cfg().drawBackend != v) dev.nitrogenium.render.region.RegionRenderer.requestReload();
								cfg().drawBackend = v;
							}, Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)).withStatus(OptionPages::sodiumStatus),
					new BooleanOption("directional_face_culling", () -> cfg().directionalFaceCulling,
							v -> cfg().directionalFaceCulling = v, Impact.of(Level.HIGH, Target.GPU, Level.MEDIUM)).withStatus(OptionPages::sodiumStatus),
					new SectionOption("chunks"),
					new BooleanOption("memory_guard", () -> cfg().memoryGuard, v -> cfg().memoryGuard = v,
							Impact.of(Level.MEDIUM, Target.MEMORY, Level.NONE)),
					new BooleanOption("budgeted_chunk_uploads", () -> cfg().budgetedChunkUploads,
							v -> cfg().budgetedChunkUploads = v, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)).withStatus(OptionPages::sodiumStatus),
					new SliderOption("chunk_upload_budget", 0.5, 6.0, 0.25,
							v -> Component.translatable("nitrogenium.unit.ms", String.format(Locale.ROOT, "%.1f", v)),
							() -> cfg().chunkUploadBudgetMs, v -> cfg().chunkUploadBudgetMs = v,
							Impact.of(Level.MEDIUM, Target.GPU, Level.LOW)).withStatus(OptionPages::sodiumStatus),
					new BooleanOption("camera_priority_rebuilds", () -> cfg().cameraPriorityRebuilds,
							v -> cfg().cameraPriorityRebuilds = v, Impact.of(Level.LOW, Target.CPU, Level.NONE)).withStatus(OptionPages::sodiumStatus),
					new VanillaOption("chunk_builder", Options::prioritizeChunkUpdates, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)),
					SliderOption.ofInt("chunk_update_threads", 0, 8, 1,
							v -> v < 0.5
									? Component.translatable("nitrogenium.value.auto_threads",
									ThreadBudget.workerThreads(cfg(), EnvironmentDetector.get()))
									: Component.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().chunkUpdateThreads, v -> cfg().chunkUpdateThreads = v,
							Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)),
					new BooleanOption("limit_worker_threads", () -> cfg().limitWorkerThreads,
							v -> cfg().limitWorkerThreads = v, Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)),
					new BooleanOption("always_defer_chunk_updates", () -> cfg().alwaysDeferChunkUpdates,
							v -> cfg().alwaysDeferChunkUpdates = v, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)).withStatus(OptionPages::sodiumStatus),
					new BooleanOption("pooled_chunk_snapshots", () -> cfg().pooledChunkSnapshots,
							v -> cfg().pooledChunkSnapshots = v, Impact.of(Level.LOW, Target.MEMORY, Level.LOW)).withStatus(OptionPages::sodiumStatus));

			case GPU -> List.of(
					new BooleanOption("auto_driver_workarounds", () -> cfg().autoDriverWorkarounds,
							v -> cfg().autoDriverWorkarounds = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("improved_transparency", Options::improvedTransparency, Impact.of(Level.HIGH, Target.GPU, Level.HIGH)),
					new VanillaOption("cutout_leaves", Options::cutoutLeaves, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new VanillaOption("weather_radius", Options::weatherRadius, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new BooleanOption("cached_gl_state", () -> cfg().cachedGlState,
							v -> cfg().cachedGlState = v, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)),
					new SectionOption("animations"),
					new BooleanOption("animate_water", () -> cfg().animateWater,
							v -> cfg().animateWater = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new BooleanOption("animate_lava", () -> cfg().animateLava,
							v -> cfg().animateLava = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new BooleanOption("animate_fire", () -> cfg().animateFire,
							v -> cfg().animateFire = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new BooleanOption("animate_portal", () -> cfg().animatePortal,
							v -> cfg().animatePortal = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new BooleanOption("animate_other", () -> cfg().animateOther,
							v -> cfg().animateOther = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)));

			case CULLING -> List.of(
					new SectionOption("cull_entities"),
					new BooleanOption("entity_culling", () -> cfg().entityCulling,
							v -> cfg().entityCulling = v, Impact.of(Level.HIGH, Target.GPU_CPU, Level.LOW)),
					new BooleanOption("leaves_culling", () -> cfg().leavesCulling, v -> {
								if (cfg().leavesCulling != v) dev.nitrogenium.render.region.RegionRenderer.requestReload();
								cfg().leavesCulling = v;
							}, Impact.of(Level.HIGH, Target.GPU, Level.LOW)),
					new BooleanOption("block_entity_culling", () -> cfg().blockEntityCulling,
							v -> cfg().blockEntityCulling = v, Impact.of(Level.HIGH, Target.GPU_CPU, Level.LOW)),
					new BooleanOption("cull_players", () -> cfg().cullPlayers,
							v -> cfg().cullPlayers = v, Impact.of(Level.LOW, Target.GPU_CPU, Level.LOW)),
					SliderOption.ofInt("block_entity_distance", 16, 64, 8,
							v -> v >= 64 ? Component.translatable("nitrogenium.value.vanilla_distance")
									: Component.translatable("nitrogenium.value.blocks", (int) Math.round(v)),
							() -> cfg().blockEntityDistance, v -> cfg().blockEntityDistance = v,
							Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.MEDIUM)),
					new VanillaOption("entity_distance", Options::entityDistanceScaling, Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)),
					new SectionOption("cull_particles"),
					new BooleanOption("thin_particles", () -> cfg().thinParticles, v -> cfg().thinParticles = v, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)),
					SliderOption.ofInt("max_particles", 500, 16384, 500,
							v -> v >= 16384 ? Component.translatable("nitrogenium.value.vanilla_particles")
									: Component.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().maxParticles, v -> cfg().maxParticles = v,
							Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)),
					SliderOption.ofInt("particle_distance", 16, 128, 8,
							v -> v >= 128 ? Component.translatable("nitrogenium.value.unlimited")
									: Component.translatable("nitrogenium.value.blocks", (int) Math.round(v)),
							() -> cfg().particleDistance, v -> cfg().particleDistance = v,
							Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)));

			case GOVERNOR -> List.of(
					new ActionOption("benchmark", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.setScreen(new dev.nitrogenium.bench.BenchmarkScreen(mc.screen)); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("auto_tuning"),
					new BooleanOption("governor", () -> cfg().governorEnabled,
							v -> cfg().governorEnabled = v, Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new CycleOption<>("target_fps", List.of(30, 60, 90, 120, 144, 165, 240),
							v -> Component.literal(v + " FPS"),
							() -> cfg().targetFps, v -> cfg().targetFps = v,
							Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new CycleOption<>("menu_fps_limit", List.of(0, 15, 30, 60),
							v -> v == 0 ? Component.translatable("nitrogenium.value.unlimited") : Component.literal(v + " FPS"),
							() -> cfg().menuFpsLimit, v -> cfg().menuFpsLimit = v,
							Impact.of(Level.LOW, Target.GPU_CPU, Level.HIGH)),
					new CycleOption<>("background_fps_limit", List.of(0, 5, 10, 15, 30),
							v -> v == 0 ? Component.translatable("nitrogenium.value.unlimited") : Component.literal(v + " FPS"),
							() -> cfg().backgroundFpsLimit, v -> cfg().backgroundFpsLimit = v,
							Impact.of(Level.NONE, Target.GPU_CPU, Level.HIGH)),
					new BooleanOption("dynamic_resolution", () -> cfg().dynamicResolution,
							v -> cfg().dynamicResolution = v, Impact.of(Level.HIGH, Target.GPU, Level.HIGH)),
					new SliderOption("min_render_scale", 0.25, 1.0, 0.05, OptionPages::percent,
							() -> cfg().minRenderScale, v -> cfg().minRenderScale = v,
							Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new BooleanOption("thermal_aware", () -> cfg().thermalAware,
							v -> cfg().thermalAware = v, Impact.of(Level.LOW, Target.NONE, Level.HIGH)),
					new SectionOption("system"),
					SliderOption.ofInt("reserved_cores", 1, 4, 1,
							v -> Component.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().reservedCores, v -> cfg().reservedCores = v,
							Impact.of(Level.LOW, Target.CPU, Level.HIGH)),
					new BooleanOption("jvm_tuning", () -> cfg().jvmTuning,
							v -> cfg().jvmTuning = v, Impact.of(Level.HIGH, Target.MEMORY, Level.LOW))
							.withStatus(() -> Component.translatable("nitrogenium.jvm.status."
									+ dev.nitrogenium.core.jvm.JvmTuner.status().name().toLowerCase(Locale.ROOT))),
					new BooleanOption("replace_video_settings", () -> cfg().replaceVideoSettings,
							v -> cfg().replaceVideoSettings = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("yield_to_other_mods", () -> cfg().yieldToOtherMods,
							v -> cfg().yieldToOtherMods = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));
		};
	}

	/** Every vanilla option shown in any tab (used for Undo snapshots). */
	public static List<OptionInstance<?>> allVanilla(Options options) {
		List<OptionInstance<?>> out = new ArrayList<>();
		for (Tab tab : Tab.values()) {
			if (tab == Tab.SIMPLE) continue; // repeats options of the other pages
			for (OptionControl entry : entries(tab)) {
				if (entry instanceof VanillaOption v) {
					out.add(v.option(options));
				}
			}
		}
		return out;
	}
}
