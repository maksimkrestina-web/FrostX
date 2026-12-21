package dev.nitrogenium.util.map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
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
 * Waypoints per world (singleplayer save or server address), stored in
 * config/nitrogenium/waypoints/&lt;world&gt;.json. Shown as markers with name and distance on screen
 * and as dots on the minimap. A death adds one automatically.
 */
public final class Waypoints {
	public static final class Waypoint {
		public String name;
		public int x, y, z;
		public String dimension;
		public int color;
		public boolean visible = true;
		// on-screen label cache (not saved): rebuilt when the shown distance or the name changes
		transient String label;
		transient String labelName;
		transient long labelKey = Long.MIN_VALUE;
		transient int labelWidth;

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
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> load(client));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			LIST.clear();
			worldKey = null;
		});
	}

	public static List<Waypoint> all() {
		return LIST;
	}

	// Identifier#toString builds a new string per call; asked several times per frame (HUD, minimap)
	private static net.minecraft.registry.RegistryKey<net.minecraft.world.World> dimensionKey;
	private static String dimensionName = "";

	public static String dimension(MinecraftClient client) {
		if (client.world == null) return "";
		var key = client.world.getRegistryKey();
		if (key != dimensionKey) {
			dimensionName = key.getValue().toString();
			dimensionKey = key;
		}
		return dimensionName;
	}

	private static String key(MinecraftClient client) {
		String k;
		if (client.isInSingleplayer() && client.getServer() != null) {
			k = "sp_" + client.getServer().getSaveProperties().getLevelName();
		} else if (client.getCurrentServerEntry() != null) {
			k = "mp_" + client.getCurrentServerEntry().address;
		} else {
			k = "unknown";
		}
		return k.replaceAll("[^A-Za-z0-9._\\-\\u0400-\\u04FF]", "_");
	}

	private static Path file(String key) {
		return FabricLoader.getInstance().getConfigDir().resolve("nitrogenium").resolve("waypoints").resolve(key + ".json");
	}

	private static void load(MinecraftClient client) {
		LIST.clear();
		worldKey = key(client);
		Path f = file(worldKey);
		if (!Files.exists(f)) return;
		try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
			List<Waypoint> loaded = GSON.fromJson(r, new TypeToken<List<Waypoint>>() {
			}.getType());
			if (loaded != null) for (Waypoint w : loaded) if (w != null && w.name != null && w.dimension != null) LIST.add(w);
		} catch (Exception e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not read waypoints {}: {}", f, e.toString());
		}
	}

	public static void save() {
		if (worldKey == null) return;
		Path f = file(worldKey);
		try {
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(f, StandardCharsets.UTF_8)) {
				GSON.toJson(LIST, w);
			}
		} catch (Exception e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not save waypoints {}: {}", f, e.toString());
		}
	}

	/** Adds a waypoint at the player's feet. */
	public static Waypoint addHere(MinecraftClient client, String name) {
		if (client.player == null) return null;
		if (worldKey == null) worldKey = key(client);
		var p = client.player.getBlockPos();
		Waypoint w = new Waypoint(name, p.getX(), p.getY(), p.getZ(), dimension(client), COLORS[LIST.size() % COLORS.length]);
		LIST.add(w);
		save();
		return w;
	}

	/** Adds a waypoint at a given block (full-screen map). */
	public static Waypoint addAt(MinecraftClient client, String name, int x, int y, int z) {
		if (client.world == null) return null;
		if (worldKey == null) worldKey = key(client);
		Waypoint w = new Waypoint(name, x, y, z, dimension(client), COLORS[LIST.size() % COLORS.length]);
		LIST.add(w);
		save();
		return w;
	}

	public static String nextName() {
		return Text.translatable("nitrogenium.waypoint.default_name", LIST.size() + 1).getString();
	}

	/** Client tick: death waypoint. */
	public static void onTick(MinecraftClient client) {
		if (client.player == null) {
			wasDead = false;
			return;
		}
		boolean dead = client.player.isDead();
		if (dead && !wasDead && NitrogeniumConfig.get().deathWaypoint) {
			Waypoint w = addHere(client, Text.translatable("nitrogenium.waypoint.death",
					java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))).getString());
			if (w != null) w.color = 0xFFF87171;
			save();
		}
		wasDead = dead;
	}

	/** Render thread, right after the world: the matrices the markers are projected with. */
	public static void capture(MinecraftClient client, Matrix4f[] matrices) {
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
		var cam = client.gameRenderer.getCamera().getCameraPos();
		camX = cam.x;
		camY = cam.y;
		camZ = cam.z;
		haveMatrices = true;
	}

	/** HUD: a diamond, the name and the distance over every visible waypoint in front of the camera. */
	public static void renderMarkers(DrawContext c, MinecraftClient client) {
		if (!haveMatrices || LIST.isEmpty() || client.player == null) return;
		String dim = dimension(client);
		TextRenderer tr = client.textRenderer;
		int sw = c.getScaledWindowWidth(), sh = c.getScaledWindowHeight();
		for (Waypoint w : LIST) {
			if (!w.visible || !w.dimension.equals(dim)) continue;
			double dx = w.x + 0.5 - camX, dy = w.y + 1.2 - camY, dz = w.z + 0.5 - camZ;
			VIEW_PROJ.transform(V.set((float) dx, (float) dy, (float) dz, 1f));
			if (V.w <= 0.05f) continue;
			float nx = V.x / V.w, ny = V.y / V.w;
			if (nx < -1.2f || nx > 1.2f || ny < -1.2f || ny > 1.2f) continue;
			int sx = Math.round((nx * 0.5f + 0.5f) * sw);
			int sy = Math.round((0.5f - ny * 0.5f) * sh);
			double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
			// what the label shows: whole metres below 1 km, tenths of a km above (sign keeps the two apart)
			long key = dist < 1000 ? Math.round(dist) : -1L - Math.round(dist / 100.0);
			if (w.label == null || key != w.labelKey || w.name != w.labelName) {
				w.label = w.name + "  " + (dist < 1000 ? String.format(Locale.ROOT, "%.0f m", dist) : String.format(Locale.ROOT, "%.1f km", dist / 1000));
				w.labelKey = key;
				w.labelName = w.name;
				w.labelWidth = tr.getWidth(w.label);
			}
			String label = w.label;
			int lw = w.labelWidth;
			// diamond marker with a dark 1px rim (readable on snow and in caves alike), then a glass label
			for (int i = 0; i <= 4; i++) {
				c.fill(sx - i, sy - 4 + i, sx + i + 1, sy - 3 + i, 0xB0000000);
				c.fill(sx - i, sy + 4 - i, sx + i + 1, sy + 5 - i, 0xB0000000);
			}
			for (int i = 0; i <= 3; i++) {
				c.fill(sx - i, sy - 3 + i, sx + i + 1, sy - 2 + i, w.color);
				c.fill(sx - i, sy + 3 - i, sx + i + 1, sy + 4 - i, w.color);
			}
			int bx = sx - lw / 2 - 4, by = sy - 18;
			dev.nitrogenium.gui.cryo.CryoTheme.glass(c, bx, by, lw + 8, 12, 0xC00B1017,
					dev.nitrogenium.gui.cryo.CryoTheme.alpha(w.color, 0xB0));
			c.drawText(tr, label, sx - lw / 2, by + 2, dev.nitrogenium.gui.cryo.CryoTheme.TEXT, false);
		}
	}
}
