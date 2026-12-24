package dev.nitrogenium.gametest;

import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Chunks of the server with wrong heights or without daylight. */
public class LightPort implements FabricClientGameTest {
	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private static String look(net.minecraft.world.level.Level level, net.minecraft.world.entity.Entity p) {
		int cx = p.getBlockX() >> 4, cz = p.getBlockZ() >> 4, all = 0, heights = 0, dark = 0;
		StringBuilder where = new StringBuilder();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int z = cz - 11; z <= cz + 11; z++) for (int x = cx - 11; x <= cx + 11; x++) {
			LevelChunk c = level.getChunkSource().getChunkNow(x, z);
			if (c == null) continue;
			all++;
			int wrong = 0, black = 0;
			for (int i = 0; i < 256; i++) {
				int bx = (x << 4) + (i & 15), bz = (z << 4) + (i >> 4), y = c.getHighestSectionPosition() + 15;
				while (y > level.getMinY() && c.getBlockState(pos.set(bx, y, bz)).isAir()) y--;
				if (c.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4) != y) wrong++;
				if (level.getBrightness(LightLayer.SKY, pos.set(bx, y + 1, bz)) < 15) black++;
			}
			if (wrong > 16) heights++;
			if (black > 16) dark++;
			if (wrong > 16 || black > 16) where.append(" ").append(x).append(",").append(z).append("(").append(wrong).append("/").append(black).append(")");
		}
		return all + " chunks, wrong heights in " + heights + ", dark " + dark + ":" + where;
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		c.runOnClient(client -> {
			client.options.renderDistance().set(10);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
		});
		c.getInput().resizeWindow(427, 240);
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"send_command_feedback false", "spawn_mobs false", "advance_time false", "advance_weather false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 3500", "weather clear", "gamemode spectator @a"}) server.runCommand(s);
			server.runCommand("tp @a 78 95 132 180 20");
			c.waitTicks(100);
			int total = 0;
			for (int round = 0; round < 2; round++) for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) {
				server.runCommand("tp @a " + (78 + x * 300) + " 140 " + (132 + z * 300) + " 180 45");
				c.waitTicks(round == 0 ? 110 : 60);
				String[] found = new String[1];
				server.runOnServer(s -> found[0] = look(s.overworld(), s.overworld().players().get(0)));
				say("%d at %d %d server: %s", round, x, z, found[0]);
				c.runOnClient(client -> found[0] = look(client.level, client.player));
				say("%d at %d %d client: %s", round, x, z, found[0]);
			}
		}
		say("end");
	}
}
