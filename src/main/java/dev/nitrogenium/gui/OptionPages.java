package dev.nitrogenium.gui;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.DrawBackend;
import dev.nitrogenium.config.NitrogeniumConfig.HudPosition;
import dev.nitrogenium.config.NitrogeniumConfig.UpscaleFilter;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.cpu.threading.ThreadBudget;
import dev.nitrogenium.gui.option.ActionOption;
import dev.nitrogenium.gui.option.BooleanOption;
import dev.nitrogenium.gui.option.CycleOption;
import dev.nitrogenium.gui.option.Impact;
import dev.nitrogenium.gui.option.Impact.Level;
import dev.nitrogenium.gui.option.Impact.Target;
import dev.nitrogenium.gui.option.OptionControl;
import dev.nitrogenium.gui.option.SliderOption;
import dev.nitrogenium.gui.option.VanillaOption;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Contents of the tabs of {@link NitrogeniumOptionsScreen}. */
public final class OptionPages {
	public enum Tab {
		GENERAL, UTILITIES, HUD, TERRAIN, GPU, CULLING, GOVERNOR;

		public Text title() {
			return Text.translatable("nitrogenium.tab." + name().toLowerCase(Locale.ROOT));
		}
	}

	private OptionPages() {
	}

	private static NitrogeniumConfig cfg() {
		return NitrogeniumConfig.get();
	}

	/** Empty in normal mode; in companion mode says Sodium draws the world. */
	private static Text sodiumStatus() {
		return dev.nitrogenium.compat.Compat.SODIUM
				? Text.translatable("nitrogenium.status.sodium_terrain").formatted(net.minecraft.util.Formatting.GOLD)
				: Text.empty();
	}

	private static Text percent(double v) {
		return Text.literal(Math.round(v * 100.0) + "%");
	}

	private static Text enumText(Enum<?> e) {
		return Text.translatable("nitrogenium.value." + e.name().toLowerCase(Locale.ROOT));
	}

	public static List<OptionControl> entries(Tab tab) {
		List<OptionControl> list = baseEntries(tab);
		if (tab == Tab.GENERAL && dev.nitrogenium.compat.Compat.IRIS) {
			List<OptionControl> withShaders = new java.util.ArrayList<>();
			withShaders.add(new ActionOption("shader_packs", OptionPages::openShaderPacks, Impact.of(Level.HIGH, Target.GPU, Level.NONE))
					.withStatus(() -> Text.translatable(dev.nitrogenium.compat.Compat.shadersActive()
							? "nitrogenium.status.shaders_on" : "nitrogenium.status.shaders_off")));
			withShaders.addAll(list);
			return withShaders;
		}
		return list;
	}

	/** Opens Iris's shader pack picker; reflection keeps Iris optional. */
	private static void openShaderPacks() {
		net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
		try {
			Class<?> cls = Class.forName("net.irisshaders.iris.gui.screen.ShaderPackScreen");
			mc.setScreen((net.minecraft.client.gui.screen.Screen) cls
					.getConstructor(net.minecraft.client.gui.screen.Screen.class).newInstance(mc.currentScreen));
		} catch (Throwable t) {
			dev.nitrogenium.Nitrogenium.LOGGER.warn("[Nitrogenium] Could not open the Iris shader pack screen", t);
		}
	}

	private static List<OptionControl> baseEntries(Tab tab) {
		return switch (tab) {
			case GENERAL -> List.of(
					new VanillaOption("view_distance", GameOptions::getViewDistance, Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new VanillaOption("simulation_distance", GameOptions::getSimulationDistance, Impact.of(Level.MEDIUM, Target.CPU, Level.MEDIUM)),
					new VanillaOption("brightness", GameOptions::getGamma, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new VanillaOption("biome_blend", GameOptions::getBiomeBlendRadius, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)),
					new VanillaOption("chunk_fade", GameOptions::getChunkFade, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("smooth_lighting", GameOptions::getAo, Impact.of(Level.LOW, Target.CPU, Level.LOW)),
					new VanillaOption("clouds", GameOptions::getCloudRenderMode, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new VanillaOption("cloud_distance", GameOptions::getCloudRenderDistance, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("particles", GameOptions::getParticles, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.MEDIUM)),
					new VanillaOption("entity_shadows", GameOptions::getEntityShadows, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("mipmaps", GameOptions::getMipmapLevels, Impact.of(Level.LOW, Target.MEMORY, Level.LOW)),
					new VanillaOption("texture_filtering", GameOptions::getTextureFiltering, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new VanillaOption("anisotropy", GameOptions::getMaxAnisotropy, Impact.of(Level.MEDIUM, Target.MEMORY, Level.MEDIUM)),
					new VanillaOption("max_fps", GameOptions::getMaxFps, Impact.of(Level.NONE, Target.NONE, Level.HIGH)),
					new VanillaOption("vsync", GameOptions::getEnableVsync, Impact.of(Level.NONE, Target.NONE, Level.MEDIUM)));

			case UTILITIES -> List.of(
					new SliderOption("render_scale", 0.25, 1.0, 0.05, OptionPages::percent,
							() -> cfg().renderScale, v -> cfg().renderScale = v,
							Impact.of(Level.HIGH, Target.GPU, Level.HIGH))
							.withStatus(() -> dev.nitrogenium.compat.Compat.IRIS
									? Text.translatable("nitrogenium.status.iris_scale").formatted(net.minecraft.util.Formatting.GOLD)
									: Text.empty()),
					new CycleOption<>("upscale_filter", Arrays.asList(UpscaleFilter.values()), OptionPages::enumText,
							() -> cfg().upscaleFilter, v -> cfg().upscaleFilter = v,
							Impact.of(Level.NONE, Target.GPU, Level.NONE)),
					new SliderOption("zoom_level", 2.0, 20.0, 0.5,
							v -> Text.literal(String.format(Locale.ROOT, "%.1f\u00d7", v)),
							() -> cfg().zoomLevel, v -> cfg().zoomLevel = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_toggle", () -> cfg().zoomToggle, v -> cfg().zoomToggle = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_smooth", () -> cfg().zoomSmooth, v -> cfg().zoomSmooth = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_scroll", () -> cfg().zoomScroll, v -> cfg().zoomScroll = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_reduce_sensitivity", () -> cfg().zoomReduceSensitivity,
							v -> cfg().zoomReduceSensitivity = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("zoom_hide_hand", () -> cfg().zoomHideHand, v -> cfg().zoomHideHand = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("freelook_toggle", () -> cfg().freelookToggle, v -> cfg().freelookToggle = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("fullbright", () -> cfg().fullbright, v -> cfg().fullbright = v, Impact.of(Level.NONE, Target.NONE, Level.NONE))
							.withStatus(() -> dev.nitrogenium.compat.Compat.shadersActive()
									? Text.translatable("nitrogenium.status.shader_light").formatted(net.minecraft.util.Formatting.GOLD)
									: Text.empty()),
					new BooleanOption("hide_weather", () -> cfg().hideWeather, v -> cfg().hideWeather = v,
							Impact.of(Level.LOW, Target.GPU, Level.NONE)),
					new BooleanOption("durability_warning", () -> cfg().durabilityWarning, v -> cfg().durabilityWarning = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("death_coordinates", () -> cfg().deathCoordinates, v -> cfg().deathCoordinates = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));

			case HUD -> List.of(
					new ActionOption("hud_editor", () -> { var mc = net.minecraft.client.MinecraftClient.getInstance(); mc.setScreen(new dev.nitrogenium.gui.hud.HudEditorScreen(mc.currentScreen)); }, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SliderOption("hud_scale", 0.5, 1.5, 0.05, OptionPages::percent, () -> cfg().hudScale, v -> cfg().hudScale = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new SliderOption("hud_opacity", 0.0, 1.0, 0.05, OptionPages::percent, () -> cfg().hudOpacity, v -> cfg().hudOpacity = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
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
					new BooleanOption("info_hud", () -> cfg().infoHud, v -> cfg().infoHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_coords", () -> cfg().infoHudCoords, v -> cfg().infoHudCoords = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_facing", () -> cfg().infoHudFacing, v -> cfg().infoHudFacing = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_biome", () -> cfg().infoHudBiome, v -> cfg().infoHudBiome = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_light", () -> cfg().infoHudLight, v -> cfg().infoHudLight = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_fps", () -> cfg().infoHudFps, v -> cfg().infoHudFps = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_temperature", () -> cfg().infoHudTemperature, v -> cfg().infoHudTemperature = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("info_hud_time", () -> cfg().infoHudTime, v -> cfg().infoHudTime = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("look_at_hud", () -> cfg().lookAtHud, v -> cfg().lookAtHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("durability_hud", () -> cfg().durabilityHud, v -> cfg().durabilityHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));

			case TERRAIN -> List.of(
					new CycleOption<>("draw_backend", Arrays.asList(DrawBackend.values()), OptionPages::enumText,
							() -> cfg().drawBackend, v -> {
								if (cfg().drawBackend != v) dev.nitrogenium.render.region.RegionRenderer.requestReload();
								cfg().drawBackend = v;
							}, Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)).withStatus(OptionPages::sodiumStatus),
					new BooleanOption("directional_face_culling", () -> cfg().directionalFaceCulling,
							v -> cfg().directionalFaceCulling = v, Impact.of(Level.HIGH, Target.GPU, Level.MEDIUM)).withStatus(OptionPages::sodiumStatus),
					new BooleanOption("budgeted_chunk_uploads", () -> cfg().budgetedChunkUploads,
							v -> cfg().budgetedChunkUploads = v, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)).withStatus(OptionPages::sodiumStatus),
					new SliderOption("chunk_upload_budget", 0.5, 6.0, 0.25,
							v -> Text.translatable("nitrogenium.unit.ms", String.format(Locale.ROOT, "%.1f", v)),
							() -> cfg().chunkUploadBudgetMs, v -> cfg().chunkUploadBudgetMs = v,
							Impact.of(Level.MEDIUM, Target.GPU, Level.LOW)).withStatus(OptionPages::sodiumStatus),
					new BooleanOption("camera_priority_rebuilds", () -> cfg().cameraPriorityRebuilds,
							v -> cfg().cameraPriorityRebuilds = v, Impact.of(Level.LOW, Target.CPU, Level.NONE)).withStatus(OptionPages::sodiumStatus),
					new VanillaOption("chunk_builder", GameOptions::getChunkBuilderMode, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)),
					SliderOption.ofInt("chunk_update_threads", 0, 8, 1,
							v -> v < 0.5
									? Text.translatable("nitrogenium.value.auto_threads",
									ThreadBudget.workerThreads(cfg(), EnvironmentDetector.get()))
									: Text.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().chunkUpdateThreads, v -> cfg().chunkUpdateThreads = v,
							Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)),
					new BooleanOption("limit_worker_threads", () -> cfg().limitWorkerThreads,
							v -> cfg().limitWorkerThreads = v, Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)),
					new BooleanOption("always_defer_chunk_updates", () -> cfg().alwaysDeferChunkUpdates,
							v -> cfg().alwaysDeferChunkUpdates = v, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)).withStatus(OptionPages::sodiumStatus));

			case GPU -> List.of(
					new BooleanOption("auto_driver_workarounds", () -> cfg().autoDriverWorkarounds,
							v -> cfg().autoDriverWorkarounds = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption("improved_transparency", GameOptions::getImprovedTransparency, Impact.of(Level.HIGH, Target.GPU, Level.HIGH)),
					new VanillaOption("cutout_leaves", GameOptions::getCutoutLeaves, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new VanillaOption("weather_radius", GameOptions::getWeatherRadius, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)));

			case CULLING -> List.of(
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
							v -> v >= 64 ? Text.translatable("nitrogenium.value.vanilla_distance")
									: Text.translatable("nitrogenium.value.blocks", (int) Math.round(v)),
							() -> cfg().blockEntityDistance, v -> cfg().blockEntityDistance = v,
							Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.MEDIUM)),
					SliderOption.ofInt("max_particles", 500, 16384, 500,
							v -> v >= 16384 ? Text.translatable("nitrogenium.value.vanilla_particles")
									: Text.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().maxParticles, v -> cfg().maxParticles = v,
							Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)),
					SliderOption.ofInt("particle_distance", 16, 128, 8,
							v -> v >= 128 ? Text.translatable("nitrogenium.value.unlimited")
									: Text.translatable("nitrogenium.value.blocks", (int) Math.round(v)),
							() -> cfg().particleDistance, v -> cfg().particleDistance = v,
							Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.LOW)),
					new VanillaOption("entity_distance", GameOptions::getEntityDistanceScaling, Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)));

			case GOVERNOR -> List.of(
					new BooleanOption("governor", () -> cfg().governorEnabled,
							v -> cfg().governorEnabled = v, Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new CycleOption<>("target_fps", List.of(30, 60, 90, 120, 144, 165, 240),
							v -> Text.literal(v + " FPS"),
							() -> cfg().targetFps, v -> cfg().targetFps = v,
							Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new CycleOption<>("menu_fps_limit", List.of(0, 15, 30, 60),
							v -> v == 0 ? Text.translatable("nitrogenium.value.unlimited") : Text.literal(v + " FPS"),
							() -> cfg().menuFpsLimit, v -> cfg().menuFpsLimit = v,
							Impact.of(Level.LOW, Target.GPU_CPU, Level.HIGH)),
					new BooleanOption("dynamic_resolution", () -> cfg().dynamicResolution,
							v -> cfg().dynamicResolution = v, Impact.of(Level.HIGH, Target.GPU, Level.HIGH)),
					new SliderOption("min_render_scale", 0.25, 1.0, 0.05, OptionPages::percent,
							() -> cfg().minRenderScale, v -> cfg().minRenderScale = v,
							Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)),
					new BooleanOption("thermal_aware", () -> cfg().thermalAware,
							v -> cfg().thermalAware = v, Impact.of(Level.LOW, Target.NONE, Level.HIGH)),
					SliderOption.ofInt("reserved_cores", 1, 4, 1,
							v -> Text.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().reservedCores, v -> cfg().reservedCores = v,
							Impact.of(Level.LOW, Target.CPU, Level.HIGH)),
					new BooleanOption("jvm_tuning", () -> cfg().jvmTuning,
							v -> cfg().jvmTuning = v, Impact.of(Level.HIGH, Target.MEMORY, Level.LOW))
							.withStatus(() -> Text.translatable("nitrogenium.jvm.status."
									+ dev.nitrogenium.core.jvm.JvmTuner.status().name().toLowerCase(Locale.ROOT))),
					new BooleanOption("replace_video_settings", () -> cfg().replaceVideoSettings,
							v -> cfg().replaceVideoSettings = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new BooleanOption("yield_to_other_mods", () -> cfg().yieldToOtherMods,
							v -> cfg().yieldToOtherMods = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)));
		};
	}

	/** Every vanilla option shown in any tab (used for Undo snapshots). */
	public static List<SimpleOption<?>> allVanilla(GameOptions options) {
		List<SimpleOption<?>> out = new ArrayList<>();
		for (Tab tab : Tab.values()) {
			for (OptionControl entry : entries(tab)) {
				if (entry instanceof VanillaOption v) {
					out.add(v.option(options));
				}
			}
		}
		return out;
	}
}
