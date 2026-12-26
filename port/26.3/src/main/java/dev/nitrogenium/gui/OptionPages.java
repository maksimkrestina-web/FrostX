package dev.nitrogenium.gui;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.render.light.Lighting;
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
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

/** Contents of the tabs of {@link NitrogeniumOptionsScreen}. */
public final class OptionPages {
	public enum Tab {
		/** The few settings most players need; the other pages hold everything. */
		SIMPLE, GENERAL, UTILITIES, HUD, THEME, SHADERS, TERRAIN, FAR, GPU, CULLING, GOVERNOR;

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

	/** What the threads are doing right now. */
	private static Component threads() {
		int[] n = dev.nitrogenium.cpu.threading.SmartThreads.now();
		return n == null ? Component.empty() : Component.translatable("nitrogenium.status.threads" + n[0], n[1], n[2]);
	}

	/** Empty in normal mode; in companion mode says Sodium draws the world. */
	private static Component sodiumStatus() {
		return dev.nitrogenium.compat.Compat.SODIUM
				? Component.translatable("nitrogenium.status.sodium_terrain").withStyle(net.minecraft.ChatFormatting.GOLD)
				: Component.empty();
	}

	/** Who draws the world now. */
	private static Component drawnBy() {
		if (dev.nitrogenium.compat.Compat.SODIUM) return sodiumStatus();
		String now = I18n.get(dev.nitrogenium.terrain.DrawChoice.way() == NitrogeniumConfig.DrawWay.GAME ? "nitrogenium.status.drawn_by_game" : "nitrogenium.status.drawn_by_engine");
		return Component.literal(now + (dev.nitrogenium.terrain.DrawChoice.measured() ? I18n.get("nitrogenium.status.draw_measured") : ""));
	}

	private static Component percent(double v) {
		return Component.literal(Math.round(v * 100.0) + "%");
	}

	private static Component enumText(Enum<?> e) {
		return Component.translatable("nitrogenium.value." + e.name().toLowerCase(Locale.ROOT));
	}

	private static Component farText(Enum<?> e) {
		return Component.translatable("nitrogenium.far." + e.getDeclaringClass().getSimpleName().substring(3).toLowerCase(Locale.ROOT) + "." + e.name().toLowerCase(Locale.ROOT));
	}

	private static Component farDistance(int v) {
		if (v == 0 || v < 0 && FarWorld.distance() == 0) return Component.translatable(v == 0 ? "nitrogenium.far.off" : "nitrogenium.far.auto_off");
		return v < 0 ? Component.translatable("nitrogenium.far.auto", 64) : Component.translatable("nitrogenium.far.chunks", v);
	}

	private static Component farStatus() {
		String why = FarWorld.obstacle();
		return why == null ? Component.empty() : Component.translatable(why).withStyle(net.minecraft.ChatFormatting.GOLD);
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
			mc.gui.setScreen((net.minecraft.client.gui.screens.Screen) cls
					.getConstructor(net.minecraft.client.gui.screens.Screen.class).newInstance(mc.gui.screen()));
		} catch (Throwable t) {
			dev.nitrogenium.Nitrogenium.LOGGER.warn("[Nitrogenium] Could not open the Iris shader pack screen", t);
		}
	}


	// ---------------------------------------------------------------- built-in shaders

	private static LightSettings sh() {
		return cfg().shaders;
	}

	private static final Impact FREE = Impact.of(Level.NONE, Target.NONE, Level.NONE);

	private static final java.util.Set<String> LOOK_KEYS = java.util.Set.of("shader_exposure", "shader_contrast", "shader_saturation",
			"shader_warmth", "shader_shadow_hue", "shader_shadow_tone", "shader_highlight_hue", "shader_highlight_tone", "shader_vignette", "shader_grain");
	/** What a quality level decides; the rest is taste and leaves its name alone. */
	private static final java.util.Set<String> QUALITY_KEYS = java.util.Set.of("shader_shadows", "shader_shadow_distance", "shader_entity_shadows",
			"shader_own_shadow", "shader_corners", "shader_clouds", "shader_beams", "shader_mirror", "shader_wet", "shader_detail", "shader_smooth",
			"shader_colored_light", "shader_hand_light");

	/** A manual change turns the quality level or the look into "Custom". */
	private static void touched(String key) {
		if (LOOK_KEYS.contains(key)) sh().look = LightSettings.Look.CUSTOM;
		else if (QUALITY_KEYS.contains(key)) sh().preset = LightSettings.Preset.CUSTOM;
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

	private static <E extends Enum<E>> CycleOption<E> pick(String key, E[] values, java.util.function.Supplier<E> get, java.util.function.Consumer<E> set) {
		return new CycleOption<>(key, Arrays.asList(values), OptionPages::shaderEnum, get, v -> {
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

	private static Component times(double v) {
		return Component.literal(String.format(Locale.ROOT, "×%.2f", v));
	}

	private static Component blocks(double v) {
		return Component.translatable("nitrogenium.unit.blocks", (int) Math.round(v));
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

	/** Built-in shaders, render scale and the light overlay call OpenGL directly. */
	private static Component openGlStatus() {
		return dev.nitrogenium.compat.GlContext.available() ? Component.empty()
				: Component.translatable("nitrogenium.status.needs_opengl").withStyle(net.minecraft.ChatFormatting.GOLD);
	}

	/** Why the shaders are not running although they are switched on. */
	private static Component shaderStatus() {
		String fail = Lighting.failure();
		if (fail != null) return Component.translatable("nitrogenium.status.shader_failed", fail).withStyle(net.minecraft.ChatFormatting.RED);
		String obstacle = Lighting.obstacle();
		return obstacle == null ? Component.empty() : Component.translatable(obstacle).withStyle(net.minecraft.ChatFormatting.GOLD);
	}

	private static List<OptionControl> shaderEntries() {
		return List.of(
				new ChoiceOption<>("shader_quality", Arrays.asList(LightSettings.Preset.OFF, LightSettings.Preset.LOW, LightSettings.Preset.MEDIUM,
						LightSettings.Preset.HIGH, LightSettings.Preset.ULTRA), OptionPages::shaderEnum,
						() -> sh().enabled ? sh().preset : LightSettings.Preset.OFF,
						v -> {
							sh().apply(v);
							if (sh().enabled) Lighting.retry();
						}, FREE, () -> Component.translatable("nitrogenium.shader.preset.custom")).withStatus(OptionPages::shaderStatus),
				new VanillaOption("graphics_api", Options::preferredGraphicsBackend, FREE),
				new CycleOption<>("shader_look", Arrays.asList(LightSettings.Look.values()), OptionPages::shaderEnum,
						() -> sh().look, v -> sh().applyLook(v), FREE),
				new BooleanOption("shader_auto_reduce", () -> sh().autoReduce, v -> sh().autoReduce = v, FREE),

				new SectionOption("shader_light", true),
				sl("shader_sun_light", 0.4, 1.8, 0.05, OptionPages::percent, () -> sh().sunLight, v -> sh().sunLight = v),
				sl("shader_sky_light", 0.4, 1.8, 0.05, OptionPages::percent, () -> sh().skyLight, v -> sh().skyLight = v),
				sl("shader_lamp_light", 0.3, 2, 0.05, OptionPages::percent, () -> sh().lampLight, v -> sh().lampLight = v),
				sl("shader_cave_light", 0, 4, 0.1, OptionPages::percent, () -> sh().caveLight, v -> sh().caveLight = v),
				tg("shader_colored_light", () -> sh().coloredLight, v -> sh().coloredLight = v),
				tg("shader_hand_light", () -> sh().handLight, v -> sh().handLight = v),

				new SectionOption("shader_shadows", true),
				pick("shader_shadows", LightSettings.Shadows.values(), () -> sh().shadows, v -> sh().shadows = v),
				sl("shader_shadow_distance", 48, 256, 16, OptionPages::blocks, () -> sh().shadowDistance, v -> sh().shadowDistance = v),
				sl("shader_shadow_softness", 0, 1, 0.05, OptionPages::percent, () -> sh().shadowSoftness, v -> sh().shadowSoftness = v),
				tg("shader_entity_shadows", () -> sh().entityShadows, v -> sh().entityShadows = v),
				tg("shader_own_shadow", () -> sh().ownShadow, v -> sh().ownShadow = v),
				sl("shader_corners", 0, 1, 0.05, OptionPages::percent, () -> sh().corners, v -> sh().corners = v),

				new SectionOption("shader_sky", true),
				tg("shader_clouds", () -> sh().clouds, v -> sh().clouds = v),
				sl("shader_cloud_cover", 0, 1, 0.02, OptionPages::percent, () -> sh().cloudCover, v -> sh().cloudCover = v),
				sl("shader_cloud_height", 160, 400, 8, v -> Component.literal("Y " + (int) Math.round(v)), () -> sh().cloudHeight, v -> sh().cloudHeight = v),
				sl("shader_haze", 0, 3, 0.1, OptionPages::percent, () -> sh().haze, v -> sh().haze = v),
				sl("shader_beams", 0, 2, 0.1, OptionPages::percent, () -> sh().beams, v -> sh().beams = v),

				new SectionOption("shader_water", true),
				tg("shader_mirror", () -> sh().mirror, v -> sh().mirror = v),
				sl("shader_waves", 0, 2, 0.1, OptionPages::percent, () -> sh().waves, v -> sh().waves = v),
				sl("shader_clarity", 0, 1, 0.05, OptionPages::percent, () -> sh().clarity, v -> sh().clarity = v),

				new SectionOption("shader_plants", true),
				sl("shader_wind_leaves", 0, 2, 0.1, OptionPages::percent, () -> sh().windLeaves, v -> sh().windLeaves = v),
				sl("shader_wind_plants", 0, 2, 0.1, OptionPages::percent, () -> sh().windPlants, v -> sh().windPlants = v),
				tg("shader_wet", () -> sh().wetGround, v -> sh().wetGround = v),

				new SectionOption("shader_camera", true),
				pick("shader_detail", LightSettings.Detail.values(), () -> sh().detail, v -> sh().detail = v),
				tg("shader_smooth", () -> sh().smoothEdges, v -> sh().smoothEdges = v),
				sl("shader_sharpness", 0, 1, 0.05, OptionPages::percent, () -> sh().sharpness, v -> sh().sharpness = v),
				sl("shader_glow", 0, 2, 0.1, OptionPages::percent, () -> sh().glow, v -> sh().glow = v),
				sl("shader_adaptation", 0, 1, 0.05, OptionPages::percent, () -> sh().adaptation, v -> sh().adaptation = v),

				new SectionOption("shader_color", true),
				sl("shader_exposure", -2, 2, 0.1, OptionPages::stops, () -> sh().exposure, v -> sh().exposure = v),
				sl("shader_contrast", 0.7, 1.4, 0.02, OptionPages::times, () -> sh().contrast, v -> sh().contrast = v),
				sl("shader_saturation", 0, 1.6, 0.02, OptionPages::percent, () -> sh().saturation, v -> sh().saturation = v),
				sl("shader_warmth", -1, 1, 0.05, OptionPages::signed, () -> sh().warmth, v -> sh().warmth = v),
				sl("shader_shadow_hue", 0, 360, 5, OptionPages::hue, () -> sh().shadowHue, v -> sh().shadowHue = v),
				sl("shader_shadow_tone", 0, 1, 0.05, OptionPages::percent, () -> sh().shadowTone, v -> sh().shadowTone = v),
				sl("shader_highlight_hue", 0, 360, 5, OptionPages::hue, () -> sh().highlightHue, v -> sh().highlightHue = v),
				sl("shader_highlight_tone", 0, 1, 0.05, OptionPages::percent, () -> sh().highlightTone, v -> sh().highlightTone = v),
				sl("shader_vignette", 0, 1, 0.05, OptionPages::percent, () -> sh().vignette, v -> sh().vignette = v),
				sl("shader_grain", 0, 1, 0.05, OptionPages::percent, () -> sh().grain, v -> sh().grain = v));
	}

	/** What the short page shows, in this order; "#" starts a section. */
	private static final String[] SIMPLE_KEYS = {"perf_profile",
			"#simple_speed", "view_distance", "far_distance", "max_fps", "render_scale", "benchmark", "report",
			"#simple_look", "shader_quality", "shader_shadows", "theme", "theme_palette", "brightness", "fullbright",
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
			if (o != null) out.add(o); // e.g. no shadows on 1.21.1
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
									: openGlStatus()),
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
					new BooleanOption("zoom_range", () -> cfg().zoomRange, v -> cfg().zoomRange = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_cinematic", () -> cfg().zoomCinematic, v -> cfg().zoomCinematic = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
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
					new CycleOption<>("sort_order", Arrays.asList(dev.nitrogenium.util.inv.InventoryTweaks.Order.values()), OptionPages::enumText, () -> cfg().sortOrder, v -> cfg().sortOrder = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("slot_locks", () -> cfg().slotLocks, v -> cfg().slotLocks = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("chest_search", () -> cfg().chestSearch, v -> cfg().chestSearch = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("item_info", () -> cfg().itemInfo, v -> cfg().itemInfo = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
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
					new BooleanOption("chat_heads", () -> cfg().chatHeads, v -> cfg().chatHeads = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("chat_stack", () -> cfg().chatStack, v -> cfg().chatStack = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("auto_reconnect", () -> cfg().autoReconnect, v -> cfg().autoReconnect = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("shot_preview", () -> cfg().shotPreview, v -> cfg().shotPreview = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("screenshots_to_gallery", () -> cfg().screenshotsToGallery, v -> cfg().screenshotsToGallery = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new ActionOption("screenshot_gallery", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.gui.setScreen(new dev.nitrogenium.util.shots.ScreenshotScreen(mc.gui.screen())); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("map"),
					new BooleanOption("minimap", () -> cfg().minimap, v -> cfg().minimap = v, Impact.of(Level.LOW, Target.CPU, Level.LOW)),
					new BooleanOption("minimap_rotate", () -> cfg().minimapRotate, v -> cfg().minimapRotate = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("minimap_3d", () -> cfg().minimap3d, v -> cfg().minimap3d = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					SliderOption.ofInt("minimap_tilt", 30, 80, 2, v -> Component.literal((int) Math.round(v) + "\u00b0"),
							() -> cfg().minimapTilt, v -> cfg().minimapTilt = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new CycleOption<>("minimap_zoom", Arrays.asList(1, 2, 4), v -> Component.literal(v + "\u00d7"),
							() -> cfg().minimapZoom, v -> cfg().minimapZoom = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					SliderOption.ofInt("minimap_size", 64, 160, 8, v -> Component.literal((int) Math.round(v) + " px"),
							() -> cfg().minimapSize, v -> cfg().minimapSize = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("waypoints", () -> cfg().waypoints, v -> cfg().waypoints = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("death_waypoint", () -> cfg().deathWaypoint, v -> cfg().deathWaypoint = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("waypoints_linked", () -> cfg().waypointsLinked, v -> cfg().waypointsLinked = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new ActionOption("waypoint_list", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.gui.setScreen(new dev.nitrogenium.util.map.WaypointScreen(mc.gui.screen())); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("misc"),
					new BooleanOption("easter_eggs", () -> cfg().easterEggs, v -> cfg().easterEggs = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("ascent_curse", () -> cfg().ascentCurse, v -> cfg().ascentCurse = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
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
					new ActionOption("hud_editor", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.gui.setScreen(new dev.nitrogenium.gui.hud.HudEditorScreen(mc.gui.screen())); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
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
					new BooleanOption("gear_percent", () -> cfg().gearPercent, v -> cfg().gearPercent = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("keys_hud", () -> cfg().keysHud, v -> cfg().keysHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("effects_hud", () -> cfg().effectsHud, v -> cfg().effectsHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("food_info", () -> cfg().foodInfo, v -> cfg().foodInfo = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));

			case THEME -> List.of(
					new BooleanOption("theme", () -> cfg().theme, v -> cfg().theme = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new ChoiceOption<>("theme_palette", Arrays.asList(dev.nitrogenium.gui.theme.Palette.values()), p -> Component.translatable("nitrogenium.palette." + p.name().toLowerCase(Locale.ROOT)),
							() -> cfg().themePalette, v -> cfg().themePalette = v, Impact.of(Level.NONE, Target.NONE, Level.NONE), null),
					new SliderOption("theme_clear", 0.0, 0.6, 0.05, OptionPages::percent, () -> cfg().themeClear, v -> cfg().themeClear = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("theme_parts"),
					new BooleanOption("theme_menus", () -> cfg().themeMenus, v -> cfg().themeMenus = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("theme_windows", () -> cfg().themeWindows, v -> cfg().themeWindows = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("theme_hud", () -> cfg().themeHud, v -> cfg().themeHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("theme_hearts", () -> cfg().themeHearts, v -> cfg().themeHearts = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("theme_chat", () -> cfg().themeChat, v -> cfg().themeChat = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("theme_title", () -> cfg().themeTitle, v -> cfg().themeTitle = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("theme_smooth", () -> cfg().themeSmooth, v -> cfg().themeSmooth = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));

			case TERRAIN -> List.of(
					new SectionOption("renderer"),
					new CycleOption<>("draw_backend", Arrays.asList(DrawBackend.values()), OptionPages::enumText,
							() -> cfg().drawBackend, v -> {
								cfg().drawBackend = v;
							}, Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)).withStatus(OptionPages::drawnBy),
					new ActionOption("draw_choice", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.gui.setScreen(new dev.nitrogenium.bench.ChoiceScreen(mc.gui.screen())); }, Impact.of(Level.HIGH, Target.GPU_CPU, Level.NONE)),
					new SectionOption("chunks"),
					new BooleanOption("memory_guard", () -> cfg().memoryGuard, v -> cfg().memoryGuard = v,
							Impact.of(Level.MEDIUM, Target.MEMORY, Level.NONE)),
					SliderOption.ofInt("chunk_update_threads", 0, 8, 1,
							v -> v < 0.5
									? Component.translatable("nitrogenium.value.auto_threads",
									ThreadBudget.workerThreads(cfg(), EnvironmentDetector.get()))
									: Component.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().chunkUpdateThreads, v -> cfg().chunkUpdateThreads = v,
							Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)),
					new BooleanOption("picture_first", () -> cfg().pictureFirst, v -> cfg().pictureFirst = v, Impact.of(Level.HIGH, Target.CPU, Level.NONE)),
					new BooleanOption("smart_threads", () -> cfg().smartThreads, v -> cfg().smartThreads = v, Impact.of(Level.MEDIUM, Target.CPU, Level.MEDIUM)).withStatus(OptionPages::threads),
					new BooleanOption("limit_worker_threads", () -> cfg().limitWorkerThreads,
							v -> cfg().limitWorkerThreads = v, Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)));

			case FAR -> List.of(
					new ChoiceOption<>("far_profile", Arrays.asList(FarProfile.values()), p -> Component.translatable("nitrogenium.far.profile." + p.name().toLowerCase(Locale.ROOT)),
							() -> FarProfile.of(cfg()), p -> p.apply(cfg()), Impact.of(Level.HIGH, Target.GPU, Level.MEDIUM), () -> Component.translatable("nitrogenium.value.custom_profile")),
					new CycleOption<>("far_distance", Arrays.asList(-1, 0, 32, 64, 96, 128, 192, 256), OptionPages::farDistance,
							() -> cfg().farDistance, v -> cfg().farDistance = v, Impact.of(Level.HIGH, Target.GPU, Level.MEDIUM)).withStatus(OptionPages::farStatus),
					new ActionOption("far_benchmark", () -> dev.nitrogenium.bench.Benchmark.startFar(net.minecraft.client.Minecraft.getInstance()), Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SectionOption("far_shapes"),
					new CycleOption<>("far_detail", Arrays.asList(NitrogeniumConfig.FarDetail.values()), OptionPages::farText, () -> cfg().farDetail, v -> cfg().farDetail = v, Impact.of(Level.HIGH, Target.GPU, Level.MEDIUM)),
					new BooleanOption("far_textures", () -> cfg().farTextures, v -> cfg().farTextures = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new CycleOption<>("far_plants", Arrays.asList(NitrogeniumConfig.FarPlants.values()), OptionPages::farText, () -> cfg().farPlants, v -> cfg().farPlants = v, Impact.of(Level.MEDIUM, Target.GPU, Level.LOW)),
					new BooleanOption("far_forms", () -> cfg().farShapes, v -> cfg().farShapes = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new BooleanOption("far_shadows", () -> cfg().farShadows, v -> cfg().farShadows = v, Impact.of(Level.LOW, Target.GPU, Level.MEDIUM)),
					new BooleanOption("far_smooth", () -> cfg().farSmooth, v -> cfg().farSmooth = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new SectionOption("far_look"),
					new BooleanOption("far_water", () -> cfg().farWater, v -> cfg().farWater = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new BooleanOption("far_corners", () -> cfg().farCorners, v -> cfg().farCorners = v, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new CycleOption<>("far_haze", Arrays.asList(NitrogeniumConfig.FarHaze.values()), OptionPages::farText, () -> cfg().farHaze, v -> cfg().farHaze = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new CycleOption<>("far_blur", Arrays.asList(NitrogeniumConfig.FarBlur.values()), OptionPages::farText, () -> cfg().farBlur, v -> cfg().farBlur = v, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new SectionOption("far_map"),
					new CycleOption<>("map_plants", Arrays.asList(NitrogeniumConfig.FarPlants.values()), OptionPages::farText, () -> cfg().mapPlants, v -> cfg().mapPlants = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new SectionOption("far_memory"),
					new CycleOption<>("far_memory", Arrays.asList(0, 64, 128, 256, 512, 1024, 2048),
							v -> v == 0 ? Component.translatable("nitrogenium.far.memory_auto", FarWorld.budget()) : Component.literal(v + " MB"), () -> cfg().farMemory, v -> cfg().farMemory = v, Impact.of(Level.MEDIUM, Target.MEMORY, Level.NONE)),
					new BooleanOption("remember_world", () -> cfg().rememberWorld, v -> cfg().rememberWorld = v, Impact.of(Level.LOW, Target.CPU, Level.LOW)));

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
								if (cfg().leavesCulling != v) dev.nitrogenium.terrain.Terrain.requestReload();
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
					new ActionOption("benchmark", () -> { var mc = net.minecraft.client.Minecraft.getInstance(); mc.gui.setScreen(new dev.nitrogenium.bench.BenchmarkScreen(mc.gui.screen())); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new ActionOption("report", dev.nitrogenium.core.Report::copy, Impact.of(Level.NONE, Target.NONE, Level.NONE))
							.withStatus(() -> dev.nitrogenium.core.Report.justCopied() ? Component.translatable("nitrogenium.report.copied").withStyle(net.minecraft.ChatFormatting.GREEN) : Component.empty()),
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
