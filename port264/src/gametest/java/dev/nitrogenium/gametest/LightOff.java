package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.region.SunShadows;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

public class LightOff implements FabricClientGameTest {
	private ClientGameTestContext context;
	private TestServerContext server;

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.getWindow().setWindowed(1280, 720);
			client.options.renderDistance().set(9);
			client.options.chunkSectionFadeInTime().set(0.0);
			client.options.menuBackgroundBlurriness().set(0);
			((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(true);
			NitrogeniumConfig.get().telemetryHud = false;
			LightSettings s = NitrogeniumConfig.get().shaders;
			s.apply(LightSettings.Preset.HIGH);
			s.autoReduce = false;
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(k -> {
			k.setSeed("nitro-light-7");
			k.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			k.setAllowCommands(true);
		}).create()) {
			server = world.getServer();
			run("gamerule advance_time false", "gamerule advance_weather false", "gamerule spawn_mobs false", "gamerule doDaylightCycle false", "gamerule doWeatherCycle false",
					"gamerule doMobSpawning false", "weather clear", "gamemode spectator @a", "kill @e[type=!player]");
			light(false);
			run("time set 3500", "tp @a 19.5 63 50.5 318 5");
			settle(250);
			context.waitTicks(40);
			shot("a_never_on");
			light(true);
			settle(150);
			context.waitTicks(16);
			shot("b_on");
			light(false);
			settle(150);
			shot("c_off");
			context.waitTicks(100);
			settle(150);
			shot("d_off_later");
			run("tp @a 19.5 63 52.5 318 5");
			context.waitTicks(100);
			shot("e_off_moved");
			// hand, skin, boat
			run("time set 3000", "gamemode creative @a", "fill 100 119 100 124 119 124 grass_block", "fill 100 120 100 124 126 124 air", "fill 104 119 108 110 119 114 water", "tp @a 112 120 103 0 12");
			settle(150);
			run("summon oak_boat 107 120 110", "item replace entity @a weapon.mainhand with torch", "item replace entity @a weapon.offhand with shield");
			context.runOnClient(k -> ((dev.nitrogenium.mixin.client.HudAccessor) k.gui.hud).nitrogenium$setHidden(false));
			light(true);
			context.waitTicks(20);
			settle(150);
			context.waitTicks(10);
			shot("f_hand");
			run("tp @a 107 122 107 0 50");
			context.waitTicks(16);
			shot("g_boat");
			run("tp @a 112 120 110 0 10");
			context.runOnClient(k -> k.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			context.waitTicks(16);
			shot("h_skin");
			run("time set 18000", "item replace entity @a weapon.mainhand with air");
			context.waitTicks(20);
			shot("i_skin_night");
			context.runOnClient(k -> k.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			run("time set 3000", "tp @a 119 120 104 0 60");
			context.waitTicks(16);
			shot("j_own_shadow");
			run("fill 50 88 30 70 88 60 sand", "fill 50 89 30 70 99 60 glass hollow", "fill 51 89 31 69 98 59 water", "setblock 60 89 48 sea_lantern", "fill 62 89 44 66 89 48 seagrass", "tp @a 60 92 34 0 0");
			context.waitTicks(20);
			settle(100);
			context.waitTicks(20);
			shot("k_under_water");
		}
		System.out.println("[Light] end");
	}

	private void run(String... commands) {
		for (String c : commands) server.runCommand(c);
	}

	private double lastX = 1e9;

	private void light(boolean on) {
		context.runOnClient(c -> NitrogeniumConfig.get().shaders.enabled = on);
	}

	private void at(String name, double x, double y, double z, double yaw, double pitch, int time) {
		run("time set " + time, "tp @a " + x + " " + y + " " + z + " " + yaw + " " + pitch);
		if (Math.abs(x - lastX) > 40) {
			// slow frames load few chunks: travel without the shaders
			light(false);
			settle(150);
			for (int k = 1; k <= 3; k++) {
				run("tp @a " + x + " " + (y + 12) + " " + z + " " + (yaw + k * 90) + " 25");
				settle(150);
			}
			run("tp @a " + x + " " + y + " " + z + " " + yaw + " " + pitch);
			settle(150);
			light(true);
		}
		lastX = x;
		settle(150);
		context.waitTicks(16);
		shot(name);
	}

	/** Until the chunks around are there and drawn. */
	private void settle(int least) {
		context.waitTicks(4);
		int last = -1, same = 0;
		for (int i = 0; i < 250; i++) {
			server.runOnServer(m -> {
				// the game sends few chunks to a client it takes for slow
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
			boolean drawn = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections());
			same = n == last && n >= least && drawn ? same + 1 : 0;
			if (i % 40 == 39) System.out.println("[Light] waiting: chunks " + n + " drawn " + drawn);
			last = n;
			if (same >= 8) break;
			context.waitTicks(3);
		}
	}

	private void shot(String name) {
		context.takeScreenshot("l-" + name);
		System.out.println("[Light] " + name + ": " + context.computeOnClient(c -> "running " + Lighting.running() + " finished " + Lighting.finished()
				+ " failure " + Lighting.failure() + " patched " + Lighting.patchedCount() + " maps " + SunShadows.maps() + " shadow draws " + SunShadows.drawCalls() + " chunks " + c.level.getChunkSource().getLoadedChunksCount() + " fps " + c.getFps()));
	}

	private void off(String name) {
		light(false);
		settle(150);
		shot(name);
		light(true);
		settle(150);
	}
}
