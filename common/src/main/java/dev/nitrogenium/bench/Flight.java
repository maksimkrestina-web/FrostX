package dev.nitrogenium.bench;

import com.google.gson.Gson;
import dev.nitrogenium.Nitrogenium;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * The straight flight of the moving benchmark: finds land nobody has seen, takes the player there as a
 * spectator, moves them by the clock and brings them back.
 * <p>
 * Where the player stood is written to a file first. Android may end the game at any time, and
 * without the file the player would be left far away in spectator mode; so the next visit to that
 * world finishes the way back. Used on the render thread, the server's side runs on its own thread.
 */
public final class Flight {
	/** Seconds of one run; the benchmark makes four. */
	static final double SECONDS = Double.parseDouble(System.getProperty("nitrogenium.flightSeconds", "30"));
	/** Blocks per second: about sprinting in creative flight. */
	private static final double SPEED = 20;
	/** How many regions of 512 blocks away free land is looked for. */
	private static final int STEPS = 200;

	/** Everything needed to put the player back. */
	private static final class Return {
		String dimension, mode;
		double x, y, z;
		float yaw, pitch;
		boolean flying;
	}

	private static final Gson GSON = new Gson();
	private static Lane lane;
	private static double height;
	private static int chunks;
	/** The world whose file has been looked at. */
	private static IntegratedServer visited;
	/** Set from the start of a flight until the server has put the player back. */
	private static volatile Return back;
	/** A step of the way back is running on the server. */
	private static volatile boolean busy;
	/** Who is on the way back, whether they were sent off, and for how many ticks their land is awaited. */
	private static LocalPlayer traveller;
	private static boolean sent;
	private static int waited;

	private Flight() {
	}

	/** In the folder of the world: another world is not concerned, and a copy of this one knows it too. */
	private static Path file(IntegratedServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("nitrogenium-flight-return.json");
	}

	/** Why a flight cannot start here (a translation key), or null. */
	static String refusal(Minecraft client) {
		IntegratedServer server = client.getSingleplayerServer();
		LocalPlayer p = client.player;
		if (server == null || server.isPublished() || p == null || client.gameMode == null) return "nitrogenium.bench.flight.singleplayer";
		boolean safe = p.onGround() || p.isCreative() || p.isSpectator();
		if (back != null || p.isPassenger() || p.isSleeping() || !p.isAlive() || !safe) return "nitrogenium.bench.flight.stand";
		return null;
	}

	/** Sends the player to the start of a free lane; returns a translation key when there is none. */
	static String start(Minecraft client) {
		String no = refusal(client);
		if (no != null) return no;
		IntegratedServer server = client.getSingleplayerServer();
		LocalPlayer p = client.player;
		var level = client.level;
		Path root = server.getWorldPath(LevelResource.ROOT);
		Set<Long> known = regions(DimensionType.getStorageFolder(level.dimension(), root).resolve("region"));
		int margin = client.options.getEffectiveRenderDistance() * 16 + 32;
		int px = p.getBlockX(), pz = p.getBlockZ();
		lane = Lane.find(px, pz, (int) (4 * SECONDS * SPEED), margin, STEPS, (rx, rz) -> known.contains(key(rx, rz))
				// chunks around the player may not have been saved yet
				|| Math.abs(rx * 512 + 256 - px) < 256 + margin && Math.abs(rz * 512 + 256 - pz) < 256 + margin);
		if (lane == null || !inside(client, 0) || !inside(client, 4 * SECONDS * SPEED)) return "nitrogenium.bench.flight.no_land";
		// a flat world may name a sea level far above its ground
		int ground = server.overworld().isFlat() ? level.getHeight(Heightmap.Types.MOTION_BLOCKING, px, pz) : level.getSeaLevel();
		height = level.dimensionType().hasSkyLight() ? ground + 80 : 90;

		Return r = new Return();
		r.dimension = level.dimension().toString();
		r.mode = client.gameMode.getPlayerMode().name();
		r.x = p.getX();
		r.y = p.getY();
		r.z = p.getZ();
		r.yaw = p.getYRot();
		r.pitch = p.getXRot();
		r.flying = p.getAbilities().flying;
		try {
			Files.writeString(file(server), GSON.toJson(r), StandardCharsets.UTF_8);
		} catch (java.io.IOException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not note where the player stands: {}", e.toString());
			return "nitrogenium.bench.flight.no_land";
		}
		back = r;
		sent = false;
		waited = 0;
		UUID who = p.getUUID();
		double x = lane.x() + 0.5, y = height, z = lane.z() + 0.5;
		server.execute(() -> {
			ServerPlayer sp = server.getPlayerList().getPlayer(who);
			if (sp == null) return;
			sp.setGameMode(GameType.SPECTATOR);
			sp.teleportTo(x, y, z);
		});
		Nitrogenium.LOGGER.info("[Nitrogenium] Flight from {} {} towards {} {}, height {}, {} s per run", lane.x(), lane.z(), lane.dx(), lane.dz(), height, SECONDS);
		return null;
	}

	private static boolean inside(Minecraft client, double way) {
		return client.level.getWorldBorder().isWithinBounds(lane.x() + lane.dx() * way, lane.z() + lane.dz() * way);
	}

	private static long key(int rx, int rz) {
		return (long) rx << 32 | rz & 0xFFFFFFFFL;
	}

	/** Regions with a file: "r.-1.3.mca". */
	private static Set<Long> regions(Path folder) {
		Set<Long> out = new HashSet<>();
		if (!Files.isDirectory(folder)) return out;
		try (var files = Files.newDirectoryStream(folder, "r.*.mca")) {
			for (Path f : files) {
				String[] part = f.getFileName().toString().split("\\.");
				if (part.length == 4) out.add(key(Integer.parseInt(part[1]), Integer.parseInt(part[2])));
			}
		} catch (java.io.IOException | NumberFormatException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not list {}: {}", folder, e.toString());
		}
		return out;
	}

	/** The server has moved the player to the start. */
	static boolean arrived(Minecraft client) {
		LocalPlayer p = client.player;
		return client.gameMode.getPlayerMode() == GameType.SPECTATOR && Math.abs(p.getX() - lane.x()) < 8 && Math.abs(p.getZ() - lane.z()) < 8;
	}

	/** The land around the player is there up to nearly the render distance. */
	static boolean landThere(Minecraft client) {
		int x = client.player.getBlockX() >> 4, z = client.player.getBlockZ() >> 4, r = Math.max(2, client.options.getEffectiveRenderDistance() - 2);
		var land = client.level.getChunkSource();
		return land.hasChunk(x, z) && land.hasChunk(x + r, z) && land.hasChunk(x - r, z) && land.hasChunk(x, z + r) && land.hasChunk(x, z - r);
	}

	/** Puts the player {@code seconds} of flight away from the start, looking ahead and slightly down. */
	static void place(LocalPlayer p, double seconds) {
		double way = seconds * SPEED, x = lane.x() + 0.5 + lane.dx() * way, z = lane.z() + 0.5 + lane.dz() * way;
		p.setPos(x, height, z);
		p.setDeltaMovement(Vec3.ZERO);
		p.xo = p.xOld = x;
		p.yo = p.yOld = height;
		p.zo = p.zOld = z;
		p.setYRot(lane.yaw());
		p.setXRot(15);
		p.yRotO = p.getYRot();
		p.xRotO = p.getXRot();
	}

	public static void chunkArrived() {
		chunks++;
	}

	/** Chunks the client has received since the last call. */
	static int takeChunks() {
		int n = chunks;
		chunks = 0;
		return n;
	}

	/** Every client tick: finishes a way back that a closed or killed game left open. */
	public static void onTick(Minecraft client) {
		IntegratedServer server = client.getSingleplayerServer();
		if (server != visited) {
			visited = server;
			back = null;
			if (server != null) {
				Path f = file(server);
				try {
					if (Files.isRegularFile(f)) back = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), Return.class);
				} catch (Exception e) {
					Nitrogenium.LOGGER.warn("[Nitrogenium] Could not read {}: {}", f, e.toString());
				}
			}
		}
		if (back != null && !Benchmark.running()) goBack(client);
	}

	/**
	 * Position and game mode from before the flight, in two steps: first the place, still as a spectator,
	 * and the game mode only when the land there has arrived. A player in survival mode would otherwise
	 * fall through ground the client does not have yet, and the server accepts that until its next tick.
	 * Called every tick until done. Without a world this waits for the next visit.
	 */
	static void goBack(Minecraft client) {
		Return r = back;
		IntegratedServer server = client.getSingleplayerServer();
		LocalPlayer p = client.player;
		if (r == null || busy || server == null || p == null || client.level == null) return;
		if (p != traveller) { // a new visit to the world starts over
			traveller = p;
			sent = false;
			waited = 0;
		}
		if (!sent) {
			sent = true;
			p.setYRot(r.yaw);
			p.setXRot(r.pitch);
			onServer(server, p.getUUID(), r, sp -> {
				sp.setGameMode(GameType.SPECTATOR);
				move(sp, r);
			});
			return;
		}
		if (client.isPaused()) return; // no chunks come in a paused game
		boolean there = !p.level().dimension().toString().equals(r.dimension)
				|| Math.abs(p.getX() - r.x) < 16 && Math.abs(p.getZ() - r.z) < 16 && landAt(client, r);
		if (!there && ++waited < 400) return;
		onServer(server, p.getUUID(), r, sp -> {
			move(sp, r);
			sp.noPhysics = false; // otherwise walls let the player through until the next tick
			sp.resetFallDistance();
			GameType mode = GameType.valueOf(r.mode);
			sp.setGameMode(mode);
			if (mode == GameType.CREATIVE) sp.getAbilities().flying = r.flying;
			sp.onUpdateAbilities();
			server.getPlayerList().saveAll();
			Files.deleteIfExists(file(server));
			if (back == r) back = null;
			Nitrogenium.LOGGER.info("[Nitrogenium] Player is back at {} {} {} in {} mode", r.x, r.y, r.z, r.mode);
		});
	}

	/** The chunk the player stood in and its neighbours are on the client. */
	private static boolean landAt(Minecraft client, Return r) {
		int x = (int) Math.floor(r.x) >> 4, z = (int) Math.floor(r.z) >> 4;
		for (int i = 0; i < 9; i++) if (!client.level.getChunkSource().hasChunk(x + i % 3 - 1, z + i / 3 - 1)) return false;
		return true;
	}

	private static void move(ServerPlayer sp, Return r) {
		if (sp.level().dimension().toString().equals(r.dimension)) sp.teleportTo(r.x, r.y, r.z);
	}

	private interface Step {
		void on(ServerPlayer sp) throws Exception;
	}

	private static void onServer(IntegratedServer server, UUID who, Return r, Step step) {
		busy = true;
		server.execute(() -> {
			try {
				ServerPlayer sp = server.getPlayerList().getPlayer(who);
				if (sp != null) step.on(sp); // else leaving the world just now: again on the next visit
			} catch (Exception e) {
				Nitrogenium.LOGGER.error("[Nitrogenium] Could not bring the player back", e);
				if (back == r) back = null; // the file stays for the next visit
			} finally {
				busy = false;
			}
		});
	}

	/** The player has not been put back yet. */
	public static boolean open() {
		return back != null;
	}
}
