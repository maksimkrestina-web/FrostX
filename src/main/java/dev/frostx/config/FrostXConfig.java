package dev.frostx.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.frostx.FrostX;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Unified FrostX configuration stored in {@code config/frostx.json}.
 * <p>
 * Free of Minecraft types on purpose: the mixin plugin reads it before the game classes exist.
 * All access happens on the client/render thread except the one-time read by the mixin plugin,
 * so the holder only needs a volatile reference.
 */
public final class FrostXConfig {
	public static final int CURRENT_VERSION = 1;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static volatile FrostXConfig instance;
	private static volatile boolean createdFresh;

	public int configVersion = CURRENT_VERSION;
	public String lastPreset = "";

	// ---- Tab 2: Terrain & render engine -------------------------------------------------------
	/** 0 = automatic (thermal-aware). */
	public int chunkUpdateThreads = 0;
	public boolean alwaysDeferChunkUpdates = true;
	public boolean translucencySorting = true;
	public boolean compactVertexFormat = true;
	public DrawBackend drawBackend = DrawBackend.AUTO;
	public boolean fogCulling = true;
	public boolean skyOptimizations = true;
	/** Spread finished chunk-mesh uploads over frames instead of uploading all at once. */
	public boolean budgetedChunkUploads = true;
	public double chunkUploadBudgetMs = 2.0;
	/** Build chunk sections in front of the camera first. */
	public boolean cameraPriorityRebuilds = true;
	/** Skip quad groups that face away from the camera (terrain engine stage 1). */
	public boolean directionalFaceCulling = true;
	/** Cap Minecraft's background worker pool on phones (applies after restart). */
	public boolean limitWorkerThreads = true;
	/** Write tuned G1 garbage-collector flags into the launcher profile (Pojav-family launchers). */
	public boolean jvmTuning = true;

	// ---- Tab 3: Mobile GPU & scaler -----------------------------------------------------------
	public double renderScale = 1.0;
	public UpscaleFilter upscaleFilter = UpscaleFilter.BILINEAR;
	/** Let the frame-time governor lower the 3D resolution below {@link #renderScale} when FPS drops. */
	public boolean dynamicResolution = false;
	/** Set once the resolution scaler shipped; older configs had a render scale that did nothing yet. */
	public boolean scalerIntroduced = false;

	// Entity culling
	public boolean entityCulling = true;
	public boolean blockEntityCulling = true;
	public boolean cullPlayers = false;
	/** Blocks; 64 = vanilla (no extra limit). */
	public int blockEntityDistance = 64;
	/** Blocks; 128 = unlimited. */
	public int particleDistance = 64;
	/** 16384 = vanilla. */
	public int maxParticles = 4000;
	/** FPS while a pause or settings screen is open in a world; 0 = no limit. */
	public int menuFpsLimit = 30;

	/** Skip faces between neighbouring leaf blocks even with see-through leaves. */
	public boolean leavesCulling = true;

	// Utilities
	public boolean lookAtHud = false;
	public boolean durabilityHud = false;
	public boolean durabilityWarning = true;
	public boolean deathCoordinates = true;
	public boolean infoHudLight = true;
	public boolean infoHudFps = true;
	public int lastDeathX, lastDeathY, lastDeathZ;
	public String lastDeathDimension;
	public double zoomLevel = 4.0;
	public boolean zoomToggle = false;
	public boolean zoomSmooth = true;
	public boolean zoomScroll = true;
	public boolean zoomReduceSensitivity = true;
	public boolean zoomHideHand = true;
	public boolean freelookToggle = false;
	public boolean fullbright = false;
	public boolean hideWeather = false;
	public boolean infoHud = false;
	public boolean infoHudBiome = true;
	public boolean infoHudTime = true;
	public boolean animatedTextureCulling = true;
	public boolean innerFaceCulling = true;
	public boolean glErrorSuppression = true;
	public boolean autoDriverWorkarounds = true;

	// ---- Tab 4: Culling & entities ------------------------------------------------------------
	public boolean asyncOcclusionCulling = true;
	public boolean blockEntityBaking = true;
	public int entityLodDistance = 48;
	public int maxRenderedEntities = 256;
	public boolean mergeItemsAndXp = true;
	public double mergeRadius = 1.5;

	// ---- Tab 5: Governor & advanced -----------------------------------------------------------
	public boolean governorEnabled = true;
	public int targetFps = 60;
	public double minRenderScale = 0.6;
	public boolean thermalAware = true;
	public int reservedCores = 3;
	public int offHeapArenaCapMb = 256;
	public boolean telemetryHud = false;
	public HudPosition hudPosition = HudPosition.TOP_LEFT;
	public boolean replaceVideoSettings = true;
	/** When true, FrostX mixins that overlap with Lithium/FerriteCore/etc. are skipped. */
	public boolean yieldToOtherMods = true;

	/** AUTO and REGIONS use the FrostX region renderer; VANILLA keeps a buffer and draw per section. */
	public enum DrawBackend { AUTO, REGIONS, VANILLA }

	public enum UpscaleFilter { NEAREST, BILINEAR }

	public enum HudPosition { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

	public static FrostXConfig get() {
		FrostXConfig cfg = instance;
		if (cfg == null) {
			synchronized (FrostXConfig.class) {
				cfg = instance;
				if (cfg == null) {
					cfg = load();
					instance = cfg;
				}
			}
		}
		return cfg;
	}

	/** Replaces the live config (used by Undo/Reset in the options screen). */
	public static void set(FrostXConfig cfg) {
		cfg.sanitize();
		instance = cfg;
	}

	/** True if no config file existed when FrostX started (first launch). */
	public static boolean wasCreatedFresh() {
		get();
		return createdFresh;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FrostX.MOD_ID + ".json");
	}

	public FrostXConfig copy() {
		FrostXConfig copy = GSON.fromJson(GSON.toJson(this), FrostXConfig.class);
		copy.sanitize();
		return copy;
	}

	public void sanitize() {
		if (lastPreset == null) lastPreset = "";
		if (drawBackend == null) drawBackend = DrawBackend.AUTO;
		if (upscaleFilter == null) upscaleFilter = UpscaleFilter.BILINEAR;
		if (hudPosition == null) hudPosition = HudPosition.TOP_LEFT;
		chunkUpdateThreads = clamp(chunkUpdateThreads, 0, 8);
		chunkUploadBudgetMs = clamp(chunkUploadBudgetMs, 0.5, 8.0);
		if (!scalerIntroduced) {
			// The scale slider existed before the scaler did; start from native resolution once.
			renderScale = 1.0;
			scalerIntroduced = true;
		}
		renderScale = clamp(renderScale, 0.25, 1.0);
		zoomLevel = clamp(zoomLevel, 1.5, 50.0);
		blockEntityDistance = Math.max(16, Math.min(64, blockEntityDistance));
		particleDistance = Math.max(16, Math.min(128, particleDistance));
		maxParticles = Math.max(500, Math.min(16384, maxParticles));
		if (menuFpsLimit != 0 && menuFpsLimit != 15 && menuFpsLimit != 30 && menuFpsLimit != 60) menuFpsLimit = 30;
		minRenderScale = clamp(minRenderScale, 0.25, 1.0);
		entityLodDistance = clamp(entityLodDistance, 16, 128);
		maxRenderedEntities = clamp(maxRenderedEntities, 32, 1024);
		mergeRadius = clamp(mergeRadius, 0.5, 4.0);
		reservedCores = clamp(reservedCores, 1, 4);
		offHeapArenaCapMb = clamp(offHeapArenaCapMb, 64, 1024);
		if (!java.util.Set.of(30, 60, 90, 120, 144, 165, 240).contains(targetFps)) {
			targetFps = 60;
		}
		configVersion = CURRENT_VERSION;
	}

	private static FrostXConfig load() {
		Path file = path();
		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				FrostXConfig cfg = GSON.fromJson(reader, FrostXConfig.class);
				if (cfg != null) {
					cfg.sanitize();
					createdFresh = false;
					return cfg;
				}
			} catch (IOException | JsonParseException e) {
				FrostX.LOGGER.warn("Could not read {}, backing it up and using defaults", file, e);
				try {
					Files.move(file, file.resolveSibling(FrostX.MOD_ID + ".json.broken"), StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {
					// best effort only
				}
			}
		}
		createdFresh = true;
		FrostXConfig cfg = new FrostXConfig();
		cfg.sanitize();
		return cfg;
	}

	/** Writes atomically (temp file + move) so a crash never leaves a half-written config. */
	public static void save() {
		FrostXConfig cfg = get();
		Path file = path();
		Path tmp = file.resolveSibling(FrostX.MOD_ID + ".json.tmp");
		try {
			Files.createDirectories(file.getParent());
			try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				GSON.toJson(cfg, writer);
			}
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicUnsupported) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			FrostX.LOGGER.error("Could not save {}", file, e);
		}
	}

	private static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}

	private static double clamp(double v, double min, double max) {
		if (Double.isNaN(v)) return max;
		return Math.max(min, Math.min(max, v));
	}
}
