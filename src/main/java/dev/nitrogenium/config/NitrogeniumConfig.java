package dev.nitrogenium.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.nitrogenium.Nitrogenium;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Unified Nitrogenium configuration stored in {@code config/nitrogenium.json}.
 * <p>
 * Free of Minecraft types on purpose: the mixin plugin reads it before the game classes exist.
 * All access happens on the client/render thread except the one-time read by the mixin plugin,
 * so the holder only needs a volatile reference.
 */
public final class NitrogeniumConfig {
	public static final int CURRENT_VERSION = 2;
	/** Number of HudLayout.Panel values (kept here so the config needs no client classes). */
	public static final int HUD_PANELS = 6;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static volatile NitrogeniumConfig instance;
	private static volatile boolean createdFresh;

	public int configVersion = CURRENT_VERSION;
	public String lastPreset = "";

	// ---- Tab 2: Terrain & render engine -------------------------------------------------------
	/** 0 = automatic (thermal-aware). */
	public int chunkUpdateThreads = 0;
	public boolean alwaysDeferChunkUpdates = true;
	public DrawBackend drawBackend = DrawBackend.REGIONS;
	/** Android: keeps the render distance where the heap can hold it (32 chunks on a 2 GB heap ends in a crash). */
	public boolean memoryGuard = true;

	// ---- Utilities: inventory, chat, connection, screenshots, world ------------------------------
	/** Dragging over slots with an empty cursor moves each stack (like Mouse Tweaks). */
	public boolean dragMove = true;
	/** Sort button on chests, shulker boxes and the inventory. */
	public boolean sortButton = true;
	/** Refill the selected hotbar slot when its last item is used up. */
	public boolean autoRefill = true;
	/** Status effect timers panel. */
	public boolean effectsHud = true;
	/** Button in the chat screen that opens the copyable message history. */
	public boolean chatCopy = true;
	/** Keep sprinting while moving forward. */
	public boolean autoSprint = false;
	/** Reconnect with a countdown after losing the connection to a server. */
	public boolean autoReconnect = true;
	/** Android: copy new screenshots to Pictures/Minecraft so they show up in the gallery. */
	public boolean screenshotsToGallery = true;
	/** Marks blocks where hostile mobs can spawn (block light 0). */
	public boolean lightOverlay = false;
	/** Saturation and food value next to the hotbar. */
	public boolean foodInfo = true;
	/** Ping in milliseconds instead of bars in the player list. */
	public boolean pingNumbers = true;
	/** Contents of shulker boxes (and other filled containers) in the item tooltip. */
	public boolean containerTooltip = true;
	/** Minimap in a HUD panel. */
	public boolean minimap = false;
	public int minimapSize = 96;
	/** Minimap turns with the player (heading up) instead of north up. */
	public boolean minimapRotate = false;
	/** Waypoint markers in the world and on the minimap. */
	public boolean waypoints = true;
	/** Adds a waypoint where the player dies. */
	public boolean deathWaypoint = true;
	/** Warnings for full memory, overheating and low battery. */
	public boolean healthWarnings = true;
	/** Skips two of three decorative particles (smoke, campfires, explosions, splashes). */
	public boolean thinParticles = false;
	/** Chunk border lines in the world (key in Controls). */
	public boolean chunkBorders = false;
	/** Time stamps in front of chat messages. */
	public boolean chatTimestamps = true;
	/** Marker and sound for chat messages that contain your name. */
	public boolean chatMentions = true;
	/** Info panel: speed in blocks per second. */
	public boolean infoHudSpeed = false;
	/** Info panel: the matching coordinates in the other dimension (Nether ×1/8, Overworld ×8). */
	public boolean infoHudNether = true;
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
	/** FPS while the game window is not focused (0 = no limit). */
	public int backgroundFpsLimit = 10;

	/** Skip faces between neighbouring leaf blocks even with see-through leaves. */
	public boolean leavesCulling = true;

	// Animated textures: a switched-off category stays on its current frame (no per-tick atlas copies)
	public boolean animateWater = true;
	public boolean animateLava = true;
	public boolean animateFire = true;
	public boolean animatePortal = true;
	public boolean animateOther = true;
	/**
	 * Water, lava and portal textures pause while no drawn section shows them (no settings entry:
	 * there is no visible difference; false brings back vanilla's always-on animation).
	 */
	public boolean animateOnlyVisible = true;

	/** Built-in shaders save GL state from Blaze3D's cache instead of glGet (no driver stalls). */
	public boolean cachedGlState = true;
	/** Experimental: reuse the arrays of the per-frame chunk-section copies made for meshing. */
	public boolean pooledChunkSnapshots = false;
	/**
	 * Mixin packages to leave out at startup (applies after restart), for tracking down conflicts:
	 * "cull", "render.terrain", "render.shader", "render.entity", "render.anim", "util", "world".
	 * Starting the game with {@code -Dnitrogenium.safeMode=true} leaves out all of them.
	 */
	public java.util.List<String> disabledModules = new java.util.ArrayList<>();

	// Interface: what each panel shows, look, positions
	public boolean hudShowFps = true;
	public boolean hudShowFrameLine = true;
	public boolean hudShowChunkLine = false;
	public boolean hudShowGraph = true;
	public boolean hudShowDiagnostics = false;
	public boolean hudShowTemperature = true;
	public boolean infoHudCoords = true;
	public boolean infoHudFacing = true;
	public boolean infoHudTemperature = false;
	/** Panel background opacity, 0.0-1.0. */
	public double hudOpacity = 0.7;
	/** Size of all Nitrogenium panels relative to the GUI scale. */
	public double hudScale = 1.0;
	/** Per panel (telemetry, info, look-at, durability): position as a fraction of free space; -1 = automatic. */
	public double[][] hudPositions = {{-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}};

	/** Built-in shaders (post-processing). */
	public dev.nitrogenium.render.post.ShaderSettings shaders = new dev.nitrogenium.render.post.ShaderSettings();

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
	public boolean autoDriverWorkarounds = true;

	// ---- Tab 4: Culling & entities ------------------------------------------------------------
	// (settings that were never wired to anything were removed; old config files still load,
	// Gson ignores the unknown keys)

	// ---- Tab 5: Governor & advanced -----------------------------------------------------------
	public boolean governorEnabled = true;
	public int targetFps = 60;
	public double minRenderScale = 0.6;
	public boolean thermalAware = true;
	public int reservedCores = 3;
	public boolean telemetryHud = false;
	public HudPosition hudPosition = HudPosition.TOP_LEFT;
	public boolean replaceVideoSettings = true;
	/** When true, Nitrogenium mixins that overlap with Lithium/FerriteCore/etc. are skipped. */
	public boolean yieldToOtherMods = true;

	/** AUTO and REGIONS use the Nitrogenium region renderer; VANILLA keeps a buffer and draw per section. */
	public enum DrawBackend { AUTO, REGIONS, VANILLA }

	public enum UpscaleFilter { NEAREST, BILINEAR }

	public enum HudPosition { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

	public static NitrogeniumConfig get() {
		NitrogeniumConfig cfg = instance;
		if (cfg == null) {
			synchronized (NitrogeniumConfig.class) {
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
	public static void set(NitrogeniumConfig cfg) {
		cfg.sanitize();
		instance = cfg;
	}

	/** True if no config file existed when Nitrogenium started (first launch). */
	public static boolean wasCreatedFresh() {
		get();
		return createdFresh;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(Nitrogenium.MOD_ID + ".json");
	}

	public NitrogeniumConfig copy() {
		NitrogeniumConfig copy = GSON.fromJson(GSON.toJson(this), NitrogeniumConfig.class);
		copy.sanitize();
		return copy;
	}

	public void sanitize() {
		if (shaders == null) shaders = new dev.nitrogenium.render.post.ShaderSettings();
		shaders.sanitize();
		if (lastPreset == null) lastPreset = "";
		if (drawBackend == null) drawBackend = DrawBackend.REGIONS;
		if (configVersion < 2) {
			// v2: Nitrogenium's own chunk renderer is the explicit default (once, for existing configs too)
			drawBackend = DrawBackend.REGIONS;
			memoryGuard = true;
		}
		if (upscaleFilter == null) upscaleFilter = UpscaleFilter.BILINEAR;
		if (hudPosition == null) hudPosition = HudPosition.TOP_LEFT;
		if (disabledModules == null) disabledModules = new java.util.ArrayList<>();
		chunkUpdateThreads = clamp(chunkUpdateThreads, 0, 8);
		chunkUploadBudgetMs = clamp(chunkUploadBudgetMs, 0.5, 8.0);
		if (!scalerIntroduced) {
			// The scale slider existed before the scaler did; start from native resolution once.
			renderScale = 1.0;
			scalerIntroduced = true;
		}
		renderScale = clamp(renderScale, 0.25, 1.0);
		zoomLevel = clamp(zoomLevel, 1.5, 50.0);
		hudOpacity = clamp(hudOpacity, 0.0, 1.0);
		minimapSize = (int) clamp(minimapSize, 64, 160);
		hudScale = clamp(hudScale, 0.5, 1.5);
		int panels = HUD_PANELS;
		if (hudPositions == null) hudPositions = new double[0][];
		if (hudPositions.length != panels) {
			// a panel was added: keep the positions the player already set for the others
			double[][] grown = new double[panels][];
			for (int i = 0; i < panels; i++) grown[i] = i < hudPositions.length ? hudPositions[i] : null;
			hudPositions = grown;
		}
		for (int i = 0; i < panels; i++) {
			if (hudPositions[i] == null || hudPositions[i].length != 2) hudPositions[i] = new double[]{-1, -1};
		}
		blockEntityDistance = Math.max(16, Math.min(64, blockEntityDistance));
		particleDistance = Math.max(16, Math.min(128, particleDistance));
		maxParticles = Math.max(500, Math.min(16384, maxParticles));
		if (menuFpsLimit != 0 && menuFpsLimit != 15 && menuFpsLimit != 30 && menuFpsLimit != 60) menuFpsLimit = 30;
		if (!java.util.Set.of(0, 5, 10, 15, 30).contains(backgroundFpsLimit)) backgroundFpsLimit = 10;
		minRenderScale = clamp(minRenderScale, 0.25, 1.0);
		reservedCores = clamp(reservedCores, 1, 4);
		if (!java.util.Set.of(30, 60, 90, 120, 144, 165, 240).contains(targetFps)) {
			targetFps = 60;
		}
		configVersion = CURRENT_VERSION;
	}

	private static NitrogeniumConfig load() {
		Path file = path();
		Path legacy = FabricLoader.getInstance().getConfigDir().resolve("frostx.json");
		if (!Files.exists(file) && Files.exists(legacy)) {
			// the mod was called FrostX before: keep the player's settings
			try {
				Files.copy(legacy, file);
			} catch (IOException ignored) {
			}
		}
		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				NitrogeniumConfig cfg = GSON.fromJson(reader, NitrogeniumConfig.class);
				if (cfg != null) {
					cfg.sanitize();
					createdFresh = false;
					return cfg;
				}
			} catch (IOException | JsonParseException e) {
				Nitrogenium.LOGGER.warn("Could not read {}, backing it up and using defaults", file, e);
				try {
					Files.move(file, file.resolveSibling(Nitrogenium.MOD_ID + ".json.broken"), StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {
					// best effort only
				}
			}
		}
		createdFresh = true;
		NitrogeniumConfig cfg = new NitrogeniumConfig();
		cfg.sanitize();
		return cfg;
	}

	/** Writes atomically (temp file + move) so a crash never leaves a half-written config. */
	public static void save() {
		NitrogeniumConfig cfg = get();
		Path file = path();
		Path tmp = file.resolveSibling(Nitrogenium.MOD_ID + ".json.tmp");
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
			Nitrogenium.LOGGER.error("Could not save {}", file, e);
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
