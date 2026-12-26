package dev.nitrogenium.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.nitrogenium.Nitrogenium;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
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
 * <p>
 * Loading is tolerant: the file is read as a JSON tree and every field is taken over on its own, so
 * one bad value (wrong type, unknown enum name, NaN) only resets that field instead of throwing the
 * whole file away. Nested objects (the shader settings) are merged the same way. Every value then
 * goes through {@link #sanitize()} (ranges, allowed steps, missing objects) and the version
 * migrations. A file that is not JSON at all is kept as {@code nitrogenium.json.broken-<time>}; a
 * file with bad fields is kept once as {@code nitrogenium.json.invalid-<time>} before being
 * rewritten. Writing goes to a temporary file that is flushed to disk and then moved over the
 * old one, and only when the content changed.
 */
public final class NitrogeniumConfig {
	/** 2: own region renderer as the default backend. 3: tolerant loading, HUD positions validated. 4: one engine for all. */
	public static final int CURRENT_VERSION = 4;
	/** Number of HudLayout.Panel values (kept here so the config needs no client classes). */
	public static final int HUD_PANELS = 10;

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static volatile NitrogeniumConfig instance;
	private static volatile boolean createdFresh;
	/** JSON of the last successful read or write, to skip writes that would change nothing. */
	private static String lastWritten;

	public int configVersion = CURRENT_VERSION;
	public String lastPreset = "";

	// ---- Tab 2: Terrain & render engine -------------------------------------------------------
	/** 0 = automatic (thermal-aware). */
	public int chunkUpdateThreads = 0;
	public DrawBackend drawBackend = DrawBackend.AUTO;
	/** For AUTO: the fastest way on the device {@link #autoWayFor}, as measured there; and the device whose player was asked. */
	public DrawWay autoWay = null;
	public String autoWayFor = "", autoWayAsked = "";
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
	/** Keeps the world one has seen on the disk, for the 3D map; which map opens. */
	public boolean rememberWorld = true, map3d = true;

	/** The far world: chunks one can see (0: off, -1: 64 on a computer, off on a phone). */
	public int farDistance = -1;
	public FarDetail farDetail = FarDetail.MEDIUM;
	public boolean farTextures = true, farShapes = true, farWater = true, farCorners = true, farSmooth = true, farShadows = true;
	public FarPlants farPlants = FarPlants.NEAR;
	/** Grass, flowers and fences on the 3D map, apart from those in the world. */
	public FarPlants mapPlants = FarPlants.NEAR;
	public FarHaze farHaze = FarHaze.NORMAL;
	public FarBlur farBlur = FarBlur.OFF;
	/** Megabytes of video memory for its shapes, 0: by itself. */
	public int farMemory = 0;

	public enum FarDetail { LOW, MEDIUM, HIGH, ULTRA }

	public enum FarPlants { OFF, NEAR, FAR }

	public enum FarHaze { OFF, LIGHT, NORMAL, THICK }

	public enum FarBlur { OFF, LIGHT, STRONG }
	public int minimapSize = 96;
	/** Minimap turns with the player (heading up) instead of north up. */
	public boolean minimapRotate = false;
	/** Small surprises, all of them; and the one that can be in the way: a dizzy moment after a quick way up from the deep. */
	public boolean easterEggs = true, ascentCurse = false;

	/** The whole interface of the game in the style of the mod, part by part. */
	public boolean theme = false;
	public boolean themeMenus = true, themeWindows = true, themeHud = true, themeHearts = true, themeChat = true, themeTitle = true, themeSmooth = true;
	/** The colours of the mod's menus and panels, and of the game's with {@link #theme}. */
	public dev.nitrogenium.gui.theme.Palette themePalette = dev.nitrogenium.gui.theme.Palette.ICE;
	/** How much of the world shines through windows. */
	public double themeClear = 0.1;
	/** Day of the last visit and of the last jerk at three, as numbers of days. */
	public long lastSeen, lastJerk;
	/** The minimap as a model seen from above at a slant, and how steeply, in degrees. */
	public boolean minimap3d = false;
	public int minimapTilt = 46;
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
	/** Cap Minecraft's background worker pool on phones (applies after restart). */
	public boolean limitWorkerThreads = true;
	/** Threads for making and building chunks follow what the player does. Off: on a PC with four cores it made no difference that could be measured. */
	public boolean smartThreads = false;
	/** Threads that can wait stand behind the one that draws (Linux, Android). */
	public boolean pictureFirst = true;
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
	/** With this {@link #blockEntityDistance} only the game's own limits count. */
	public static final int BLOCK_ENTITIES_ALL = 64;
	/** Blocks; {@link #BLOCK_ENTITIES_ALL} = no extra limit. */
	public int blockEntityDistance = BLOCK_ENTITIES_ALL;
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
	/**
	 * Mixin packages to leave out at startup (applies after restart), for tracking down conflicts:
	 * "cull", "render.terrain", "render.shader", "render.entity", "anim", "util", "world".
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
	public double[][] hudPositions = {{-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}, {-1, -1}};

	/** Built-in shaders. */
	public dev.nitrogenium.render.light.LightSettings shaders = new dev.nitrogenium.render.light.LightSettings();

	// Utilities
	/** Settings screen: every option on nine pages instead of the short page. */
	public boolean advancedMenu = false;
	/** Compass strip with waypoints at the top of the screen. */
	public boolean compassBar = false;
	/** "+12 Cobblestone (140)" when something is picked up. */
	public boolean pickupLog = true;
	/** Speed, height, dive angle, wings and rockets while gliding. */
	public boolean flightHud = true;
	/** Glow, message and sound at low health, low air and hunger. */
	public boolean dangerAlerts = true;
	/** Health points (2 = one heart) that count as low. */
	public int dangerHealth = 6;
	public boolean dangerSound = true;
	/** Stops digging before a good tool breaks (sneak to dig anyway). */
	public boolean toolGuard = false;
	public int toolGuardUses = 5;
	/** Valuable items are dropped only on a second press. */
	public boolean dropGuard = false;
	/** Selects the best hotbar tool when digging, then goes back. */
	public boolean autoTool = false;
	public boolean autoToolReturn = true;
	/** Zoom starts at the level the wheel left it at. */
	public boolean zoomRemember = false;
	/** Strength of full bright, 0.2-1. */
	public double fullbrightStrength = 1.0;
	/** Minimap magnification: 1, 2 or 4. */
	public int minimapZoom = 1;
	/** Overworld waypoints in the Nether at 1:8 and the other way round. */
	public boolean waypointsLinked = false;
	/** Info panel: real time and battery (a full-screen phone hides them). */
	public boolean infoHudClock = true;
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
	/** How far away is what one zooms at; the camera turns softly meanwhile. */
	public boolean zoomRange = true, zoomCinematic = false;
	/** Slots of the inventory that sorting and dropping leave alone, one bit for each; the button for it. */
	public long lockedSlots = 0L;
	public boolean slotLocks = true;
	public dev.nitrogenium.util.inv.InventoryTweaks.Order sortOrder = dev.nitrogenium.util.inv.InventoryTweaks.Order.KIND;
	/** A field to search in chests; food and wear in tooltips. */
	public boolean chestSearch = true, itemInfo = true;
	/** Heads of who writes; the same line again and again is one with a number. */
	public boolean chatHeads = true, chatStack = true;
	/** A small picture in the corner after a screenshot. */
	public boolean shotPreview = true;
	/** Wear in percent instead of points. */
	public boolean gearPercent = false;
	/** The keys one plays with and clicks per second. */
	public boolean keysHud = false;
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

	/** All blocks in a few commands, a list of commands for each region, every command by itself; or not the mod at all. */
	public enum DrawWay { ALL, REGIONS, SINGLE, GAME }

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
		if (shaders == null) shaders = new dev.nitrogenium.render.light.LightSettings();
		shaders.sanitize();
		if (lastPreset == null) lastPreset = "";
		if (drawBackend == null) drawBackend = DrawBackend.AUTO;
		if (configVersion < 2) {
			// v2: Nitrogenium's own chunk renderer is the explicit default (once, for existing configs too)
			drawBackend = DrawBackend.AUTO;
			memoryGuard = true;
		}
		// v4: "regions" was the default; the engine now chooses between its two ways to draw by itself
		if (configVersion < 4 && drawBackend == DrawBackend.REGIONS) drawBackend = DrawBackend.AUTO;
		if (autoWayFor == null) autoWayFor = "";
		if (autoWayAsked == null) autoWayAsked = "";
		if (upscaleFilter == null) upscaleFilter = UpscaleFilter.BILINEAR;
		if (hudPosition == null) hudPosition = HudPosition.TOP_LEFT;
		if (disabledModules == null) disabledModules = new java.util.ArrayList<>();
		chunkUpdateThreads = clamp(chunkUpdateThreads, 0, 8);
		if (!scalerIntroduced) {
			// The scale slider existed before the scaler did; start from native resolution once.
			renderScale = 1.0;
			scalerIntroduced = true;
		}
		renderScale = clamp(renderScale, 0.25, 1.0);
		zoomLevel = clamp(zoomLevel, 1.5, 50.0);
		hudOpacity = clamp(hudOpacity, 0.0, 1.0);
		themeClear = clamp(themeClear, 0.0, 0.6);
		if (sortOrder == null) sortOrder = dev.nitrogenium.util.inv.InventoryTweaks.Order.KIND;
		if (themePalette == null) themePalette = dev.nitrogenium.gui.theme.Palette.ICE;
		fullbrightStrength = clamp(fullbrightStrength, 0.2, 1.0);
		dangerHealth = clamp(dangerHealth, 2, 16);
		toolGuardUses = clamp(toolGuardUses, 1, 50);
		if (minimapZoom != 1 && minimapZoom != 2 && minimapZoom != 4) minimapZoom = 1;
		minimapSize = (int) clamp(minimapSize, 64, 160);
		minimapTilt = (int) clamp(minimapTilt, 30, 80);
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
			double[] p = hudPositions[i];
			if (p == null || p.length != 2) {
				hudPositions[i] = new double[]{-1, -1};
				continue;
			}
			// a fraction of the free space (0..1) or automatic (-1); anything else would put the panel off screen
			if (!(p[0] >= 0 && p[1] >= 0) || Double.isNaN(p[0]) || Double.isNaN(p[1])) {
				p[0] = -1;
				p[1] = -1;
			} else {
				p[0] = Math.min(1, p[0]);
				p[1] = Math.min(1, p[1]);
			}
		}
		if (lastDeathDimension != null && lastDeathDimension.isBlank()) lastDeathDimension = null;
		disabledModules.removeIf(m -> m == null || m.isBlank());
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

	/** Result of {@link #parse}: the config and what had to be dropped on the way. */
	public record Parsed(NitrogeniumConfig config, java.util.List<String> problems, boolean wasJson) {
	}

	/**
	 * Reads a config from JSON text field by field (see the class comment). Never throws: text that
	 * is not a JSON object gives the defaults with {@code wasJson == false}. No file access, no
	 * logging, so it can be tested on its own.
	 */
	public static Parsed parse(String json) {
		java.util.List<String> problems = new java.util.ArrayList<>();
		NitrogeniumConfig cfg = new NitrogeniumConfig();
		// a file from before the version field existed must run every migration
		cfg.configVersion = 1;
		JsonElement root;
		try {
			root = json == null || json.isBlank() ? null : JsonParser.parseString(json);
		} catch (JsonParseException | IllegalStateException e) {
			root = null;
		}
		if (root == null || !root.isJsonObject()) {
			NitrogeniumConfig fresh = new NitrogeniumConfig();
			fresh.sanitize();
			return new Parsed(fresh, problems, false);
		}
		merge(cfg, root.getAsJsonObject(), "", problems);
		cfg.sanitize();
		return new Parsed(cfg, problems, true);
	}

	/** Copies every public instance field present in {@code json} into {@code target}, one by one. */
	private static void merge(Object target, JsonObject json, String path, java.util.List<String> problems) {
		for (Field f : target.getClass().getFields()) {
			int mod = f.getModifiers();
			if (Modifier.isStatic(mod) || Modifier.isFinal(mod) || Modifier.isTransient(mod)) continue;
			JsonElement value = json.get(f.getName());
			if (value == null) continue;
			String name = path + f.getName();
			try {
				Object current = f.get(target);
				if (value.isJsonObject() && current != null && isSettingsObject(f.getType())) {
					merge(current, value.getAsJsonObject(), name + ".", problems);
					continue;
				}
				if (value.isJsonNull() && f.getType().isPrimitive()) {
					problems.add(name);
					continue;
				}
				Object parsed = GSON.fromJson(value, f.getGenericType());
				if (parsed instanceof Double d && (d.isNaN() || d.isInfinite())) {
					problems.add(name);
					continue;
				}
				if (parsed == null && value.isJsonPrimitive() && f.getType().isEnum()) {
					// an enum name this version does not know: keep the default
					problems.add(name);
					continue;
				}
				f.set(target, parsed);
			} catch (RuntimeException | IllegalAccessException e) {
				problems.add(name);
			}
		}
	}

	/** Nested settings objects of ours (merged field by field), as opposed to values and collections. */
	private static boolean isSettingsObject(Class<?> type) {
		return !type.isPrimitive() && !type.isEnum() && !type.isArray() && type.getName().startsWith("dev.nitrogenium.");
	}

	private static NitrogeniumConfig load() {
		Path file = path();
		Path legacy = FabricLoader.getInstance().getConfigDir().resolve("frostx.json");
		Path tmp = file.resolveSibling(Nitrogenium.MOD_ID + ".json.tmp");
		if (!Files.exists(file) && Files.exists(legacy)) {
			// the mod was called FrostX before: keep the player's settings
			try {
				Files.copy(legacy, file);
			} catch (IOException ignored) {
				// read the defaults instead
			}
		}
		if (!Files.exists(file) && Files.isRegularFile(tmp)) {
			// the game stopped between writing the new file and moving it into place
			try {
				Files.move(tmp, file);
				Nitrogenium.LOGGER.info("Recovered {} from an interrupted save", file);
			} catch (IOException ignored) {
				// read the defaults instead
			}
		}
		if (Files.isRegularFile(file)) {
			String text;
			try {
				text = Files.readString(file, StandardCharsets.UTF_8);
			} catch (IOException e) {
				Nitrogenium.LOGGER.warn("Could not read {}, using defaults for this session", file, e);
				createdFresh = false;
				NitrogeniumConfig cfg = new NitrogeniumConfig();
				cfg.sanitize();
				// do not overwrite a file that may only be temporarily unreadable
				lastWritten = null;
				return cfg;
			}
			Parsed parsed = parse(text);
			String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
			if (!parsed.wasJson()) {
				Nitrogenium.LOGGER.warn("{} is not valid JSON; kept as .broken-{} and using defaults", file, stamp);
				backup(file, Nitrogenium.MOD_ID + ".json.broken-" + stamp, true);
				createdFresh = true;
				return parsed.config();
			}
			if (!parsed.problems().isEmpty()) {
				Nitrogenium.LOGGER.warn("{}: invalid values reset to defaults: {} (original kept as .invalid-{})",
						file, String.join(", ", parsed.problems()), stamp);
				backup(file, Nitrogenium.MOD_ID + ".json.invalid-" + stamp, false);
			}
			createdFresh = false;
			lastWritten = parsed.problems().isEmpty() ? text : null;
			return parsed.config();
		}
		createdFresh = true;
		NitrogeniumConfig cfg = new NitrogeniumConfig();
		cfg.sanitize();
		return cfg;
	}

	private static void backup(Path file, String name, boolean move) {
		try {
			Path target = file.resolveSibling(name);
			if (move) Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
			else Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException ignored) {
			// best effort only
		}
	}

	/**
	 * Writes atomically: the JSON goes to a temporary file, is flushed to the storage device
	 * (power loss on a phone must not leave an empty file), then moved over the old file. Skipped
	 * when nothing changed since the last read or write.
	 */
	public static synchronized void save() {
		if (saveHeld) return;
		NitrogeniumConfig cfg = get();
		String json = GSON.toJson(cfg);
		if (json.equals(lastWritten)) return;
		Path file = path();
		Path tmp = file.resolveSibling(Nitrogenium.MOD_ID + ".json.tmp");
		try {
			Files.createDirectories(file.getParent());
			try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(tmp, java.nio.file.StandardOpenOption.CREATE,
					java.nio.file.StandardOpenOption.TRUNCATE_EXISTING, java.nio.file.StandardOpenOption.WRITE)) {
				java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(json.getBytes(StandardCharsets.UTF_8));
				while (buf.hasRemaining()) ch.write(buf);
				try {
					ch.force(true);
				} catch (IOException | UnsupportedOperationException ignored) {
					// not every file system supports it; the move below is still atomic where possible
				}
			}
			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicUnsupported) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}
			lastWritten = json;
		} catch (IOException e) {
			Nitrogenium.LOGGER.error("Could not save {}", file, e);
			try {
				Files.deleteIfExists(tmp);
			} catch (IOException ignored) {
				// nothing more to do
			}
		}
	}

	private static volatile boolean saveHeld;

	/** While a benchmark runs with other settings, nothing of them reaches the file. */
	public static void holdSaving(boolean hold) {
		saveHeld = hold;
	}

	private static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}

	private static double clamp(double v, double min, double max) {
		if (Double.isNaN(v)) return max;
		return Math.max(min, Math.min(max, v));
	}
}
