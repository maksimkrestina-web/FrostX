package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.region.SunShadows;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;

/** Creatures, items, effects, the hand, menus and the other worlds. */
public class LightSkin implements FabricClientGameTest {
	private ClientGameTestContext context;
	private TestServerContext server;

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.getWindow().setWindowed(1280, 720);
			client.options.renderDistance().set(7);
			client.options.chunkSectionFadeInTime().set(0.0);
			client.options.menuBackgroundBlurriness().set(0);
			client.options.hideGui = true;
			NitrogeniumConfig.get().telemetryHud = false;
			LightSettings s = NitrogeniumConfig.get().shaders;
			s.apply(LightSettings.Preset.HIGH);
			s.enabled = false;
			s.autoReduce = false;
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(k -> {
			k.setSeed("nitro-light-7");
			k.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			k.setAllowCommands(true);
		}).create()) {
			server = world.getServer();
			run("gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false", "gamerule send_command_feedback false", "weather clear", "kill @e[type=!player]", "time set 3000");
			run("tp @a 40 101 40 0 0", "gamemode spectator @a");
			settle();
			run("fill 36 99 36 60 99 60 grass_block", "fill 36 100 36 60 110 60 air", "fill 50 100 50 56 103 56 stone", "fill 50 100 50 56 102 55 air", "gamemode creative @a", "tp @a 44 100 44 0 10");
			context.waitTicks(10);
			settle();
			context.runOnClient(k -> k.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(4);
			shot("skin_off");
			light(true);
			context.waitTicks(4);
			settle();
			context.waitTicks(16);
			shot("skin_sun");
			run("tp @a 53 100 53 180 10");
			context.waitTicks(16);
			shot("skin_shade");
			run("tp @a 44 100 44 0 10", "time set 18000");
			context.waitTicks(20);
			shot("skin_night");
			run("time set 3000", "item replace entity @a armor.head with diamond_helmet", "item replace entity @a armor.chest with iron_chestplate");
			context.runOnClient(k -> k.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			context.waitTicks(16);
			shot("skin_armor");
			context.runOnClient(k -> k.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			run("tp @a 44 100 44 0 60");
			context.waitTicks(16);
			shot("own_shadow");
		}
		System.out.println("[Light] end");
	}

	private void run(String... commands) {
		for (String c : commands) server.runCommand(c);
	}

	private void light(boolean on) {
		context.runOnClient(c -> NitrogeniumConfig.get().shaders.enabled = on);
	}

	private void settle() {
		context.waitTicks(4);
		int last = -1, same = 0;
		for (int i = 0; i < 250; i++) {
			server.runOnServer(m -> {
				for (var player : m.getPlayerList().getPlayers()) {
					try {
						for (String f : new String[]{"desiredChunksPerTick", "batchQuota"}) {
							var field = player.connection.chunkSender.getClass().getDeclaredField(f);
							field.setAccessible(true);
							field.setFloat(player.connection.chunkSender, 64f);
						}
					} catch (ReflectiveOperationException e) {
						throw new RuntimeException(e);
					}
				}
			});
			int n = context.computeOnClient(c -> c.level.getChunkSource().getLoadedChunksCount());
			boolean drawn = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections() && dev.nitrogenium.render.region.RegionRenderer.regionCount() > 0);
			same = n == last && n >= 100 && drawn ? same + 1 : 0;
			last = n;
			if (same >= 6) break;
			context.waitTicks(3);
		}
	}

	private void shot(String name) {
		context.takeScreenshot("l-" + name);
		System.out.println("[Light] " + name + ": " + context.computeOnClient(c -> "running " + Lighting.running() + " finished " + Lighting.finished()
				+ " failure " + Lighting.failure() + " patched " + Lighting.patchedCount() + " maps " + SunShadows.maps() + " draws " + SunShadows.drawCalls()
				+ " quads " + SunShadows.entityQuads() + " chunks " + c.level.getChunkSource().getLoadedChunksCount() + " fps " + c.getFps()));
	}
}
