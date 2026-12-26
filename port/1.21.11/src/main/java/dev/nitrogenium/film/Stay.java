package dev.nitrogenium.film;

import dev.nitrogenium.Nitrogenium;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Where the player stood and how he played before a film was made. It lies in a file of the world too: if the game is closed in the
 * middle, the player is brought back when the world is opened again.
 */
public final class Stay {
	private static IntegratedServer looked;

	private Stay() {
	}

	private static Path file(IntegratedServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("nitrogenium-film.txt");
	}

	/** The player becomes a spectator. */
	static void leave(Minecraft client) {
		IntegratedServer server = client.getSingleplayerServer();
		var id = client.player.getUUID();
		server.execute(() -> {
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			if (p == null) return;
			try {
				Path f = file(server);
				if (!Files.exists(f)) {
					Files.write(f, List.of("" + p.getX(), "" + p.getY(), "" + p.getZ(), "" + p.getYRot(), "" + p.getXRot(), p.gameMode.getGameModeForPlayer().getName(), "" + p.getAbilities().flying));
				}
			} catch (IOException e) {
				Nitrogenium.LOGGER.error("[Nitrogenium] No film: the place of the player cannot be written down", e);
				return; // without it nobody could bring him back
			}
			p.setGameMode(GameType.SPECTATOR);
		});
	}

	static void back(Minecraft client) {
		IntegratedServer server = client.getSingleplayerServer();
		if (server == null || client.player == null) return;
		var id = client.player.getUUID();
		server.execute(() -> {
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			Path f = file(server);
			if (p == null || !Files.exists(f)) return;
			try {
				List<String> l = Files.readAllLines(f);
				p.teleportTo(p.level(), Double.parseDouble(l.get(0)), Double.parseDouble(l.get(1)), Double.parseDouble(l.get(2)), Set.of(), Float.parseFloat(l.get(3)), Float.parseFloat(l.get(4)), true);
				p.setGameMode(GameType.byName(l.get(5), GameType.SURVIVAL));
				p.getAbilities().flying = p.getAbilities().mayfly && Boolean.parseBoolean(l.get(6));
				p.onUpdateAbilities();
				p.resetFallDistance();
				Files.delete(f);
			} catch (IOException | RuntimeException e) {
				Nitrogenium.LOGGER.error("[Nitrogenium] The player could not be brought back", e);
			}
		});
	}

	/** Once in every world: after the game was closed while a film was made. */
	static void restore(Minecraft client) {
		IntegratedServer server = client.getSingleplayerServer();
		if (server == null || server == looked) return;
		looked = server;
		if (Files.exists(file(server))) back(client);
	}

	public static void forget() {
		looked = null;
	}

	/** Tells the server at once where the player is; usually the game does it with its next tick. */
	static void tell(LocalPlayer p) {
		p.connection.send(new ServerboundMovePlayerPacket.PosRot(p.position(), p.getYRot(), p.getXRot(), false, false));
	}
}
