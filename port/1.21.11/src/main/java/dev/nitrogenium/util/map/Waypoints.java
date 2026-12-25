package dev.nitrogenium.util.map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Waypoints, kept apart per world and per dimension:
 * <ul>
 *   <li>one file per singleplayer save (by its folder name, which is unique, unlike the world's
 *       display name) or per server (address in lower case, default port dropped), in
 *       config/nitrogenium/waypoints/&lt;world&gt;.json; files written under the old naming
 *       (world display name, raw address) are read once and then saved under the new name;</li>
 *   <li>each waypoint remembers its dimension, and only the current dimension's are drawn.</li>
 * </ul>
 * Saving writes a temporary file and moves it over the old one, so a crash never leaves a half
 * file. Shown as markers with name and distance on screen and as pins on the maps; a death adds
 * one automatically.
 */
public final class Waypoints {
	public static final class Waypoint {
		public String name;
		public int x, y, z;
		public String dimension;
		public int color;
		public boolean visible = true;
		/** Made by a death: goes away once visited, only the last few are kept. */
		public boolean death;
		// on-screen label cache (not saved): rebuilt when the shown distance or the name changes
		transient String label;
		transient String labelName;
		transient long labelKey = Long.MIN_VALUE;
		transient int labelWidth;
		transient String distance;
		transient int distanceWidth;

		Waypoint(String name, int x, int y, int z, String dimension, int color) {
			this.name = name;
			this.x = x;
			this.y = y;
			this.z = z;
			this.dimension = dimension;
			this.color = color;
		}
	}

	private static final int[] COLORS = {0xFF22D3EE, 0xFFF472B6, 0xFFA3E635, 0xFFFBBF24, 0xFF818CF8, 0xFFF87171, 0xFF34D399};
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final List<Waypoint> LIST = new ArrayList<>();
	private static String worldKey;
	private static boolean wasDead;

	// last world matrices (camera-relative), captured right after the world is drawn
	private static final Matrix4f VIEW_PROJ = new Matrix4f();
	private static double camX, camY, camZ;
	private static boolean haveMatrices;
	private static final Vector4f V = new Vector4f();

	private Waypoints() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			load(client);
			dev.nitrogenium.egg.Eggs.joined();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
			LIST.clear();
			worldKey = null;
			haveMatrices = false;
			dimensionKey = null;
		}));
	}

	public static List<Waypoint> all() {
		return LIST;
	}

	// Identifier#toString builds a new string per call; asked several times per frame (HUD, minimap)
	private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimensionKey;
	private static String dimensionName = "";

	public static String dimension(Minecraft client) {
		if (client.level == null) return "";
		var key = client.level.dimension();
		if (key != dimensionKey) {
			dimensionName = key.identifier().toString();
			dimensionKey = key;
		}
		return dimensionName;
	}

	private static String key(Minecraft client) {
		String k;
		if (client.isLocalServer() && client.getSingleplayerServer() != null) {
			String folder = null;
			try {
				java.nio.file.Path root = client.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize();
				if (root.getFileName() != null) folder = root.getFileName().toString();
			} catch (RuntimeException ignored) {
				// fall back to the display name
			}
			k = "sp_" + (folder != null && !folder.isBlank() ? folder : client.getSingleplayerServer().getWorldData().getLevelName());
		} else if (client.getCurrentServer() != null) {
			k = "mp_" + WorldKeys.serverKey(client.getCurrentServer().ip);
		} else {
			k = "unknown";
		}
		return WorldKeys.sanitize(k);
	}

	/** Key under the naming of older versions (world display name, raw server address). */
	private static String legacyKey(Minecraft client) {
		String k;
		if (client.isLocalServer() && client.getSingleplayerServer() != null) {
			k = "sp_" + client.getSingleplayerServer().getWorldData().getLevelName();
		} else if (client.getCurrentServer() != null) {
			k = "mp_" + client.getCurrentServer().ip;
		} else {
			return null;
		}
		return WorldKeys.sanitize(k);
	}

	/** Where the remembered world of the 3D map lies: with the save, so it goes when the save goes, or under the server's name. */
	public static Path folder(Minecraft client) {
		if (client.isLocalServer() && client.getSingleplayerServer() != null) {
			return client.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize().resolve("nitrogenium").resolve("far");
		}
		return FabricLoader.getInstance().getGameDir().resolve("nitrogenium").resolve("far").resolve(key(client));
	}

	private static Path file(String key) {
		return FabricLoader.getInstance().getConfigDir().resolve("nitrogenium").resolve("waypoints").resolve(key + ".json");
	}

	private static void load(Minecraft client) {
		LIST.clear();
		worldKey = key(client);
		Path f = file(worldKey);
		boolean migrate = false;
		if (!Files.exists(f)) {
			String legacy = legacyKey(client);
			if (legacy == null || legacy.equals(worldKey) || !Files.exists(file(legacy))) return;
			f = file(legacy);
			migrate = true;
		}
		try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
			List<Waypoint> loaded = GSON.fromJson(r, new TypeToken<List<Waypoint>>() {
			}.getType());
			if (loaded != null) {
				for (Waypoint w : loaded) {
					if (w == null || w.name == null || w.dimension == null) continue;
					if (w.name.length() > 32) w.name = w.name.substring(0, 32);
					LIST.add(w);
				}
			}
		} catch (Exception e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not read waypoints {}: {}", f, e.toString());
			return;
		}
		if (migrate) {
			// the old file stays as it is (another version of the mod may still use it)
			save();
			Nitrogenium.LOGGER.info("[Nitrogenium] Waypoints of {} moved to {}", f.getFileName(), file(worldKey).getFileName());
		}
	}

	/** Atomic write: a temporary file, then a move over the old one. */
	public static void save() {
		if (worldKey == null) return;
		Path f = file(worldKey);
		Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
		try {
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
				GSON.toJson(LIST, w);
			}
			try {
				Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			} catch (java.io.IOException atomicUnsupported) {
				Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (Exception e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not save waypoints {}: {}", f, e.toString());
			try {
				Files.deleteIfExists(tmp);
			} catch (java.io.IOException ignored) {
				// nothing more to do
			}
		}
	}

	/**
	 * Waypoints whose name contains every word of the query (case and "ё"/"е" ignored), in the
	 * current dimension only or in all of them.
	 */
	public static List<Waypoint> filter(String query, String dimension, boolean allDimensions) {
		String[] words = dev.nitrogenium.gui.option.OptionSearch.words(dev.nitrogenium.gui.option.OptionSearch.normalize(query));
		List<Waypoint> out = new ArrayList<>();
		for (Waypoint w : LIST) {
			if (!allDimensions && !w.dimension.equals(dimension)) continue;
			if (words.length > 0 && dev.nitrogenium.gui.option.OptionSearch.match(words,
					dev.nitrogenium.gui.option.OptionSearch.normalize(w.name), "") == dev.nitrogenium.gui.option.OptionSearch.NONE) continue;
			out.add(w);
		}
		return out;
	}

	/** Adds a waypoint at the player's feet. */
	public static Waypoint addHere(Minecraft client, String name) {
		if (client.player == null) return null;
		if (worldKey == null) worldKey = key(client);
		var p = client.player.blockPosition();
		Waypoint w = new Waypoint(special(name, p.getX(), p.getY(), p.getZ()), p.getX(), p.getY(), p.getZ(), dimension(client), COLORS[LIST.size() % COLORS.length]);
		LIST.add(w);
		save();
		return w;
	}

	/** Adds a waypoint at a given block (full-screen map). */
	public static Waypoint addAt(Minecraft client, String name, int x, int y, int z) {
		if (client.level == null) return null;
		if (worldKey == null) worldKey = key(client);
		Waypoint w = new Waypoint(special(name, x, y, z), x, y, z, dimension(client), COLORS[LIST.size() % COLORS.length]);
		LIST.add(w);
		save();
		return w;
	}

	/** A few places have a name of their own, if the player gave none. */
	private static String special(String name, int x, int y, int z) {
		String own = name.equals(nextName()) ? dev.nitrogenium.egg.Eggs.place(x, y, z) : null;
		return own == null ? name : own;
	}

	public static String nextName() {
		return Component.translatable("nitrogenium.waypoint.default_name", LIST.size() + 1).getString();
	}

	private static final int MAX_DEATHS = 3;
	private static int aliveTicks;

	/** Back at the place of a death: its waypoint has done its job. */
	private static void forgetVisitedDeath(Minecraft client) {
		String dim = dimension(client);
		for (int i = 0; i < LIST.size(); i++) {
			Waypoint w = LIST.get(i);
			if (!w.death || !dim.equals(w.dimension) || client.player.distanceToSqr(w.x + 0.5, w.y, w.z + 0.5) > 16) continue;
			LIST.remove(i);
			save();
			dev.nitrogenium.util.Ui.overlay(client, Component.translatable("nitrogenium.waypoint.death_reached"));
			return;
		}
	}

	private static final String OVERWORLD = "minecraft:overworld", NETHER = "minecraft:the_nether";

	/**
	 * Where a waypoint is in the given dimension: its own place, or with "linked dimensions" the
	 * matching place between Overworld and Nether (1:8). False when it has none there. A linked
	 * waypoint has no height of its own: y is NaN.
	 */
	public static boolean place(Waypoint w, String dimension, double[] out) {
		double k;
		if (dimension.equals(w.dimension)) {
			out[0] = w.x;
			out[1] = w.y;
			out[2] = w.z;
			return true;
		}
		if (!NitrogeniumConfig.get().waypointsLinked) return false;
		if (w.dimension.equals(OVERWORLD) && dimension.equals(NETHER)) k = 1 / 8.0;
		else if (w.dimension.equals(NETHER) && dimension.equals(OVERWORLD)) k = 8;
		else return false;
		out[0] = Math.floor(w.x * k);
		out[1] = Double.NaN;
		out[2] = Math.floor(w.z * k);
		return true;
	}

	/** Client tick: death waypoint. */
	public static void onTick(Minecraft client) {
		if (client.player == null) {
			wasDead = false;
			return;
		}
		boolean dead = client.player.isDeadOrDying();
		aliveTicks = dead ? 0 : aliveTicks + 1;
		if (aliveTicks > 40 && aliveTicks % 10 == 0) forgetVisitedDeath(client);
		if (dead && !wasDead && NitrogeniumConfig.get().deathWaypoint) {
			Waypoint w = addHere(client, Component.translatable("nitrogenium.waypoint.death",
					java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))).getString());
			if (w != null) {
				w.color = 0xFFF87171;
				w.death = true;
				int deaths = 0;
				for (int i = LIST.size() - 1; i >= 0; i--) if (LIST.get(i).death && ++deaths > MAX_DEATHS) LIST.remove(i);
			}
			save();
		}
		wasDead = dead;
	}

	/** Render thread, right after the world: the matrices the markers are projected with. */
	public static void capture(Minecraft client, Matrix4f[] matrices) {
		Matrix4f proj = null, viewRot = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (viewRot == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) viewRot = m;
		}
		if (proj == null) {
			haveMatrices = false;
			return;
		}
		VIEW_PROJ.set(proj);
		if (viewRot != null) VIEW_PROJ.mul(viewRot);
		var cam = client.gameRenderer.getMainCamera().position();
		camX = cam.x;
		camY = cam.y;
		camZ = cam.z;
		haveMatrices = true;
	}

	private static final double[] AT = new double[3];

	/**
	 * HUD: a diamond over every visible waypoint in front of the camera. The one looked at has its
	 * name and distance; the others only a small distance, so many waypoints do not cover the view.
	 */
	public static void renderMarkers(GuiGraphics c, Minecraft client) {
		if (!haveMatrices || LIST.isEmpty() || client.player == null) return;
		String dim = dimension(client);
		// first the plain ones, then the ones with a name on top
		for (int pass = 0; pass < 2; pass++) {
			for (Waypoint w : LIST) {
				if (w.visible && place(w, dim, AT)) marker(c, client.font, w, pass == 1);
			}
		}
	}

	private static void marker(GuiGraphics c, Font tr, Waypoint w, boolean named) {
		int sw = c.guiWidth(), sh = c.guiHeight();
		double dx = AT[0] + 0.5 - camX, dy = Double.isNaN(AT[1]) ? 0 : AT[1] + 1.2 - camY, dz = AT[2] + 0.5 - camZ;
		VIEW_PROJ.transform(V.set((float) dx, (float) dy, (float) dz, 1f));
		if (V.w <= 0.05f) return;
		float nx = V.x / V.w, ny = V.y / V.w;
		if (nx < -1.2f || nx > 1.2f || ny < -1.2f || ny > 1.2f) return;
		if (named != (Math.abs(nx) < 0.3f && Math.abs(ny) < 0.5f)) return;
		int sx = Math.round((nx * 0.5f + 0.5f) * sw);
		int sy = Math.round((0.5f - ny * 0.5f) * sh);
		double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
		// what the label shows: whole metres below 1 km, tenths of a km above (sign keeps the two apart)
		long key = dist < 1000 ? Math.round(dist) : -1L - Math.round(dist / 100.0);
		if (w.label == null || key != w.labelKey || w.name != w.labelName) {
			w.distance = dist < 1000 ? String.format(Locale.ROOT, "%.0f m", dist) : String.format(Locale.ROOT, "%.1f km", dist / 1000);
			w.label = w.name + "  " + w.distance;
			w.labelKey = key;
			w.labelName = w.name;
			w.labelWidth = tr.width(w.label);
			w.distanceWidth = tr.width(w.distance);
		}
		// diamond marker with a dark 1px rim (readable on snow and in caves alike)
		int r = named ? 3 : 2;
		int fill = dev.nitrogenium.gui.cryo.CryoTheme.alpha(w.color, named ? 0xFF : 0xC0);
		for (int i = 0; i <= r + 1; i++) {
			c.fill(sx - i, sy - r - 1 + i, sx + i + 1, sy - r + i, 0xB0000000);
			c.fill(sx - i, sy + r + 1 - i, sx + i + 1, sy + r + 2 - i, 0xB0000000);
		}
		for (int i = 0; i <= r; i++) {
			c.fill(sx - i, sy - r + i, sx + i + 1, sy - r + 1 + i, fill);
			c.fill(sx - i, sy + r - i, sx + i + 1, sy + r + 1 - i, fill);
		}
		if (!named) {
			dev.nitrogenium.util.Ui.text(c, tr, w.distance, sx - w.distanceWidth / 2, sy - 13, 0xB0E0F2FE, true);
			return;
		}
		int lw = w.labelWidth, bx = sx - lw / 2 - 4, by = sy - 18;
		dev.nitrogenium.gui.cryo.CryoTheme.glass(c, bx, by, lw + 8, 12, 0xC00B1017,
				dev.nitrogenium.gui.cryo.CryoTheme.alpha(w.color, 0xB0));
		dev.nitrogenium.util.Ui.text(c, tr, w.label, sx - lw / 2, by + 2, dev.nitrogenium.gui.cryo.CryoTheme.TEXT, false);
	}
}
