package dev.frostx.gui;

import dev.frostx.config.FrostXConfig;
import dev.frostx.config.FrostXConfig.DrawBackend;
import dev.frostx.config.FrostXConfig.HudPosition;
import dev.frostx.config.FrostXConfig.UpscaleFilter;
import dev.frostx.core.detect.EnvironmentDetector;
import dev.frostx.cpu.threading.ThreadBudget;
import dev.frostx.gui.option.BooleanOption;
import dev.frostx.gui.option.CycleOption;
import dev.frostx.gui.option.Impact;
import dev.frostx.gui.option.Impact.Level;
import dev.frostx.gui.option.Impact.Target;
import dev.frostx.gui.option.OptionEntry;
import dev.frostx.gui.option.SliderOption;
import dev.frostx.gui.option.VanillaOption;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Contents of the five tabs of {@link FrostXOptionsScreen}. */
public final class OptionPages {
	public enum Tab {
		GENERAL, TERRAIN, GPU, CULLING, GOVERNOR;

		public Text title() {
			return Text.translatable("frostx.tab." + name().toLowerCase(Locale.ROOT));
		}
	}

	private OptionPages() {
	}

	private static FrostXConfig cfg() {
		return FrostXConfig.get();
	}

	private static Text percent(double v) {
		return Text.literal(Math.round(v * 100.0) + "%");
	}

	private static Text enumText(Enum<?> e) {
		return Text.translatable("frostx.value." + e.name().toLowerCase(Locale.ROOT));
	}

	public static List<OptionEntry> entries(Tab tab) {
		return switch (tab) {
			case GENERAL -> List.of(
					new VanillaOption(GameOptions::getViewDistance),
					new VanillaOption(GameOptions::getSimulationDistance),
					new VanillaOption(GameOptions::getGamma),
					new VanillaOption(GameOptions::getBiomeBlendRadius),
					new VanillaOption(GameOptions::getChunkFade),
					new VanillaOption(GameOptions::getAo),
					new VanillaOption(GameOptions::getCloudRenderMode),
					new VanillaOption(GameOptions::getCloudRenderDistance),
					new VanillaOption(GameOptions::getParticles),
					new VanillaOption(GameOptions::getEntityShadows),
					new VanillaOption(GameOptions::getMipmapLevels),
					new VanillaOption(GameOptions::getTextureFiltering),
					new VanillaOption(GameOptions::getMaxAnisotropy),
					new VanillaOption(GameOptions::getMaxFps),
					new VanillaOption(GameOptions::getEnableVsync));

			case TERRAIN -> List.of(
					new VanillaOption(GameOptions::getChunkBuilderMode),
					SliderOption.ofInt("chunk_update_threads", 0, 8, 1,
							v -> v < 0.5
									? Text.translatable("frostx.value.auto_threads",
									ThreadBudget.workerThreads(cfg(), EnvironmentDetector.get()))
									: Text.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().chunkUpdateThreads, v -> cfg().chunkUpdateThreads = v,
							Impact.of(Level.MEDIUM, Target.CPU, Level.HIGH)).pending(),
					new BooleanOption("always_defer_chunk_updates", () -> cfg().alwaysDeferChunkUpdates,
							v -> cfg().alwaysDeferChunkUpdates = v, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)).pending(),
					new BooleanOption("translucency_sorting", () -> cfg().translucencySorting,
							v -> cfg().translucencySorting = v, Impact.of(Level.LOW, Target.CPU, Level.LOW)).pending(),
					new BooleanOption("compact_vertex_format", () -> cfg().compactVertexFormat,
							v -> cfg().compactVertexFormat = v, Impact.of(Level.HIGH, Target.MEMORY, Level.MEDIUM)).pending(),
					new CycleOption<>("draw_backend", Arrays.asList(DrawBackend.values()), OptionPages::enumText,
							() -> cfg().drawBackend, v -> cfg().drawBackend = v,
							Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)).pending(),
					new BooleanOption("fog_culling", () -> cfg().fogCulling,
							v -> cfg().fogCulling = v, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)).pending(),
					new BooleanOption("sky_optimizations", () -> cfg().skyOptimizations,
							v -> cfg().skyOptimizations = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)).pending());

			case GPU -> List.of(
					new SliderOption("render_scale", 0.5, 1.0, 0.05, OptionPages::percent,
							() -> cfg().renderScale, v -> cfg().renderScale = v,
							Impact.of(Level.HIGH, Target.GPU, Level.HIGH)).pending(),
					new CycleOption<>("upscale_filter", Arrays.asList(UpscaleFilter.values()), OptionPages::enumText,
							() -> cfg().upscaleFilter, v -> cfg().upscaleFilter = v,
							Impact.of(Level.NONE, Target.GPU, Level.NONE)).pending(),
					new BooleanOption("animated_texture_culling", () -> cfg().animatedTextureCulling,
							v -> cfg().animatedTextureCulling = v, Impact.of(Level.MEDIUM, Target.GPU_CPU, Level.MEDIUM)).pending(),
					new BooleanOption("inner_face_culling", () -> cfg().innerFaceCulling,
							v -> cfg().innerFaceCulling = v, Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)).pending(),
					new BooleanOption("gl_error_suppression", () -> cfg().glErrorSuppression,
							v -> cfg().glErrorSuppression = v, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)).pending(),
					new BooleanOption("auto_driver_workarounds", () -> cfg().autoDriverWorkarounds,
							v -> cfg().autoDriverWorkarounds = v, Impact.of(Level.LOW, Target.GPU, Level.LOW)),
					new VanillaOption(GameOptions::getImprovedTransparency),
					new VanillaOption(GameOptions::getCutoutLeaves),
					new VanillaOption(GameOptions::getWeatherRadius));

			case CULLING -> List.of(
					new BooleanOption("async_occlusion_culling", () -> cfg().asyncOcclusionCulling,
							v -> cfg().asyncOcclusionCulling = v, Impact.of(Level.HIGH, Target.GPU_CPU, Level.MEDIUM)).pending(),
					new BooleanOption("block_entity_baking", () -> cfg().blockEntityBaking,
							v -> cfg().blockEntityBaking = v, Impact.of(Level.HIGH, Target.CPU, Level.MEDIUM)).pending(),
					new VanillaOption(GameOptions::getEntityDistanceScaling),
					SliderOption.ofInt("entity_lod_distance", 16, 128, 8,
							v -> Text.translatable("frostx.value.blocks", (int) Math.round(v)),
							() -> cfg().entityLodDistance, v -> cfg().entityLodDistance = v,
							Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)).pending(),
					SliderOption.ofInt("max_rendered_entities", 32, 1024, 32,
							v -> Text.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().maxRenderedEntities, v -> cfg().maxRenderedEntities = v,
							Impact.of(Level.MEDIUM, Target.CPU, Level.MEDIUM)).pending(),
					new BooleanOption("merge_items_xp", () -> cfg().mergeItemsAndXp,
							v -> cfg().mergeItemsAndXp = v, Impact.of(Level.MEDIUM, Target.CPU, Level.LOW)).pending(),
					new SliderOption("merge_radius", 0.5, 4.0, 0.25,
							v -> Text.translatable("frostx.value.blocks", String.format(Locale.ROOT, "%.2f", v)),
							() -> cfg().mergeRadius, v -> cfg().mergeRadius = v,
							Impact.of(Level.LOW, Target.CPU, Level.LOW)).pending());

			case GOVERNOR -> List.of(
					new BooleanOption("governor", () -> cfg().governorEnabled,
							v -> cfg().governorEnabled = v, Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new CycleOption<>("target_fps", List.of(30, 60, 90, 120),
							v -> Text.literal(v + " FPS"),
							() -> cfg().targetFps, v -> cfg().targetFps = v,
							Impact.of(Level.HIGH, Target.GPU_CPU, Level.HIGH)),
					new SliderOption("min_render_scale", 0.5, 1.0, 0.05, OptionPages::percent,
							() -> cfg().minRenderScale, v -> cfg().minRenderScale = v,
							Impact.of(Level.MEDIUM, Target.GPU, Level.MEDIUM)).pending(),
					new BooleanOption("thermal_aware", () -> cfg().thermalAware,
							v -> cfg().thermalAware = v, Impact.of(Level.LOW, Target.NONE, Level.HIGH)),
					SliderOption.ofInt("reserved_cores", 1, 4, 1,
							v -> Text.literal(Integer.toString((int) Math.round(v))),
							() -> cfg().reservedCores, v -> cfg().reservedCores = v,
							Impact.of(Level.LOW, Target.CPU, Level.HIGH)).pending(),
					SliderOption.ofInt("off_heap_cap", 64, 1024, 32,
							v -> Text.literal((int) Math.round(v) + " MB"),
							() -> cfg().offHeapArenaCapMb, v -> cfg().offHeapArenaCapMb = v,
							Impact.of(Level.NONE, Target.MEMORY, Level.NONE)).pending(),
					new BooleanOption("telemetry_hud", () -> cfg().telemetryHud,
							v -> cfg().telemetryHud = v, Impact.of(Level.NONE, Target.NONE, Level.NONE)),
					new CycleOption<>("hud_position", Arrays.asList(HudPosition.values()), OptionPages::enumText,
							() -> cfg().hudPosition, v -> cfg().hudPosition = v,
							Impact.of(Level.NONE, Target.NONE, Level.NONE)),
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
			for (OptionEntry entry : entries(tab)) {
				if (entry instanceof VanillaOption v) {
					out.add(v.option(options));
				}
			}
		}
		return out;
	}
}
