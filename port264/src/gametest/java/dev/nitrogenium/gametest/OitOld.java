package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

public class OitOld implements FabricClientGameTest {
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
			NitrogeniumConfig.get().shaders.enabled = false;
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
			System.out.println("[Light] improved transparency " + context.computeOnClient(k -> k.options.improvedTransparency().get()) + " fog " + context.computeOnClient(k -> k.options.improvedFog().get()));
			shot("a_default");
			context.runOnClient(k -> k.options.improvedTransparency().set(false));
			context.waitTicks(20);
			settle(250);
			shot("b_no_oit");
			context.runOnClient(k -> { k.options.improvedTransparency().set(false); k.options.improvedFog().set(false); });
			context.waitTicks(20);
			settle(250);
			shot("c_no_oit_no_fog");
			context.runOnClient(k -> k.options.improvedTransparency().set(true));
			context.waitTicks(20);
			settle(250);
			shot("d_oit_no_fog");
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
		System.out.println("[Light] " + name + ": ok");
	}

	private void off(String name) {
		light(false);
		settle(150);
		shot(name);
		light(true);
		settle(150);
	}
}
