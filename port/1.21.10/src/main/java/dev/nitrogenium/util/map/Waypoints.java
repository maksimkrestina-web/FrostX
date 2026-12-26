package dev.nitrogenium.util.map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.option.OptionSearch;
import dev.nitrogenium.util.Ui;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Places the player has marked. Every world and every server has a file of its own (a world by its folder, whose name is unique, a
 * server by its address), and each mark knows its dimension. A file is written next to the old one and then takes its place, so
 * nothing is lost if the game ends at that moment. {@link WaypointMarkers} shows them in the world.
 */
public final class Waypoints {
	public static final class Waypoint {
		public String name;
		public int x, y, z;
		public String dimension;
		public int color;
		public boolean visible = true;
		/** Where the player died: goes once it has been visited, only the last ones are kept. */
		public boolean death;
		/** Where the player wants to go: always to be seen, at the edge of the screen if need be. One at most. */
		public boolean target;
		transient WaypointMarkers.Look look;

		Waypoint(String name, int x, int y, int z, String dimension, int color) {
			this.name = name;
			this.x = x;
			this.y = y;
			this.z = z;
			this.dimension = dimension;
			this.color = color;
		}
	}

	public static final int[] COLORS = {0xFF22D3EE, 0xFF818CF8, 0xFFF472B6, 0xFFF87171, 0xFFFBBF24, 0xFFA3E635, 0xFF34D399, 0xFFE2E8F0};
	private static final int DEATH = 0xFFF87171, DEATHS = 3, NAME = 32;
	private static final String OVERWORLD = "minecraft:overworld", NETHER = "minecraft:the_nether";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final List<Waypoint> LIST = new ArrayList<>();
	private static String world;
	private static boolean dead;
	private static int alive;

	private Waypoints() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			load(client);
			dev.nitrogenium.egg.Eggs.joined();
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
			LIST.clear();
			world = null;
			level = null;
			WaypointMarkers.forget();
		}));
	}

	public static List<Waypoint> all() {
		return LIST;
	}

	// asked several times in every frame, and making the name anew each time is work for nothing
	private static Object level;
	private static String dimension = "";

	public static String dimension(Minecraft client) {
		if (client.level == null) return "";
		if (client.level != level) {
			dimension = Ui.dimension(client.level);
			level = client.level;
		}
		return dimension;
	}

	// ---------------------------------------------------------------- on the disk

	/** Folder of the world one plays in, null on a server. */
	private static Path save(Minecraft client) {
		return client.isLocalServer() && client.getSingleplayerServer() != null ? client.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize() : null;
	}

	private static String key(Minecraft client) {
		Path save = save(client);
		String k = "unknown";
		if (save != null) {
			String folder = save.getFileName() == null ? "" : save.getFileName().toString();
			k = "sp_" + (folder.isBlank() ? client.getSingleplayerServer().getWorldData().getLevelName() : folder);
		} else if (client.getCurrentServer() != null) k = "mp_" + WorldKeys.serverKey(client.getCurrentServer().ip);
		return WorldKeys.sanitize(k);
	}

	/** What the file was called by older versions of the mod. */
	private static String oldKey(Minecraft client) {
		if (save(client) != null) return WorldKeys.sanitize("sp_" + client.getSingleplayerServer().getWorldData().getLevelName());
		return client.getCurrentServer() == null ? null : WorldKeys.sanitize("mp_" + client.getCurrentServer().ip);
	}

	/** Where the remembered world of the 3D map lies: with the save, so it goes when the save goes, or under the server's name. */
	public static Path folder(Minecraft client) {
		Path save = save(client);
		if (save != null) return save.resolve("nitrogenium").resolve("far");
		return FabricLoader.getInstance().getGameDir().resolve("nitrogenium").resolve("far").resolve(key(client));
	}

	private static Path file(String key) {
		return FabricLoader.getInstance().getConfigDir().resolve("nitrogenium").resolve("waypoints").resolve(key + ".json");
	}

	private static void load(Minecraft client) {
		LIST.clear();
		world = key(client);
		Path f = file(world);
		String old = oldKey(client);
		boolean moved = !Files.exists(f) && old != null && Files.exists(file(old));
		if (moved) f = file(old);
		if (!Files.exists(f)) return;
		try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
			List<Waypoint> read = GSON.fromJson(r, new TypeToken<List<Waypoint>>() {
			}.getType());
			if (read != null) {
				for (Waypoint p : read) {
					if (p == null || p.name == null || p.dimension == null) continue;
					p.name = named(p.name);
					LIST.add(p);
				}
			}
		} catch (IOException | RuntimeException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] The marks in {} cannot be read: {}", f, e.toString());
			return;
		}
		// the old file stays: another version of the mod may still want it
		if (moved) save();
	}

	public static void save() {
		if (world == null) return;
		Path f = file(world), next = f.resolveSibling(f.getFileName() + ".tmp");
		try {
			Files.createDirectories(f.getParent());
			try (Writer w = Files.newBufferedWriter(next, StandardCharsets.UTF_8)) {
				GSON.toJson(LIST, w);
			}
			try {
				Files.move(next, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException e) {
				// some file systems cannot do it in one step
				Files.move(next, f, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] The marks cannot be saved to {}: {}", f, e.toString());
		}
	}

	// ---------------------------------------------------------------- changing them

	/** As long as a name may be, never empty. */
	static String named(String name) {
		String n = name.strip();
		if (n.length() > NAME) n = n.substring(0, NAME).strip();
		return n.isEmpty() ? nextName() : n;
	}

	public static String nextName() {
		return Component.translatable("nitrogenium.waypoint.default_name", LIST.size() + 1).getString();
	}

	/** Where the player stands. */
	public static Waypoint addHere(Minecraft client, String name) {
		if (client.player == null) return null;
		BlockPos at = client.player.blockPosition();
		return addAt(client, name, at.getX(), at.getY(), at.getZ());
	}

	public static Waypoint addAt(Minecraft client, String name, int x, int y, int z) {
		if (client.level == null) return null;
		if (world == null) world = key(client);
		// a few places have a name of their own, if the player has given none
		String own = name.equals(nextName()) ? dev.nitrogenium.egg.Eggs.place(x, y, z) : null;
		Waypoint p = new Waypoint(named(own == null ? name : own), x, y, z, dimension(client), COLORS[LIST.size() % (COLORS.length - 1)]);
		LIST.add(p);
		save();
		return p;
	}

	public static void remove(Waypoint p) {
		LIST.remove(p);
		save();
	}

	/** Makes it the one to go to, or takes that back. */
	public static void aim(Waypoint p) {
		boolean on = !p.target;
		for (Waypoint o : LIST) o.target = false;
		p.target = on;
		if (on) p.visible = true;
		save();
	}

	/** Those with every word of the question in their name, small or large, "ё" or "е". */
	public static List<Waypoint> filter(String question, String dimension, boolean everywhere) {
		String[] words = OptionSearch.words(OptionSearch.normalize(question));
		List<Waypoint> out = new ArrayList<>();
		for (Waypoint p : LIST) {
			if (!everywhere && !p.dimension.equals(dimension)) continue;
			if (words.length == 0 || OptionSearch.match(words, OptionSearch.normalize(p.name), "") != OptionSearch.NONE) out.add(p);
		}
		return out;
	}

	/**
	 * Where it is in a dimension: its own place or, if wanted, the one that belongs to it between Overworld and Nether (eight to one);
	 * that has no height, so y is NaN. False if it is nowhere there.
	 */
	public static boolean place(Waypoint p, String dimension, double[] out) {
		if (dimension.equals(p.dimension)) {
			out[0] = p.x;
			out[1] = p.y;
			out[2] = p.z;
			return true;
		}
		if (!NitrogeniumConfig.get().waypointsLinked) return false;
		double k = p.dimension.equals(OVERWORLD) && dimension.equals(NETHER) ? 1 / 8.0 : p.dimension.equals(NETHER) && dimension.equals(OVERWORLD) ? 8 : 0;
		if (k == 0) return false;
		out[0] = Math.floor(p.x * k);
		out[1] = Double.NaN;
		out[2] = Math.floor(p.z * k);
		return true;
	}

	// ---------------------------------------------------------------- every tick

	public static void onTick(Minecraft client) {
		if (client.player == null) {
			dead = false;
			return;
		}
		boolean now = client.player.isDeadOrDying();
		alive = now ? 0 : alive + 1;
		if (now && !dead && NitrogeniumConfig.get().deathWaypoint) died(client);
		dead = now;
		if (alive > 40 && alive % 10 == 0) arrived(client);
	}

	private static void died(Minecraft client) {
		Waypoint p = addHere(client, Component.translatable("nitrogenium.waypoint.death", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))).getString());
		if (p == null) return;
		p.color = DEATH;
		p.death = true;
		int n = 0;
		for (int i = LIST.size() - 1; i >= 0; i--) if (LIST.get(i).death && ++n > DEATHS) LIST.remove(i);
		save();
	}

	/** At the place of a death, or where one wanted to go: that mark has done its work. */
	private static void arrived(Minecraft client) {
		String here = dimension(client);
		for (int i = 0; i < LIST.size(); i++) {
			Waypoint p = LIST.get(i);
			if (!p.death && !p.target || !here.equals(p.dimension) || client.player.distanceToSqr(p.x + 0.5, p.y, p.z + 0.5) > 16) continue;
			if (p.death) LIST.remove(i);
			p.target = false;
			save();
			Ui.overlay(client, p.death ? Component.translatable("nitrogenium.waypoint.death_reached") : Component.translatable("nitrogenium.waypoint.reached", p.name));
			return;
		}
	}
}
