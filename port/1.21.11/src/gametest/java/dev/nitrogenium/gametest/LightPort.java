package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.far.FarScreen;
import dev.nitrogenium.far.FarWorld;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** The far world behind the game's chunks. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private String ask(java.util.function.Function<net.minecraft.client.Minecraft, String> what) {
		return context.computeOnClient(c -> what.apply(c));
	}

	private void set(Consumer<NitrogeniumConfig> what) {
		context.runOnClient(c -> what.accept(NitrogeniumConfig.get()));
	}

	private void taken() {
		long t = System.nanoTime();
		for (int i = 0; i < 40; i++) {
			int n = context.computeOnClient(c -> Far.pending());
			if (n >= 0 && n < 40) break;
			context.waitTicks(10);
		}
		say("remembered after %.0f s: %s", (System.nanoTime() - t) / 1e9, ask(c -> Far.state()));
	}

	private void shot(String name) {
		context.waitTicks(4);
		for (int i = 0; i < 150 && !context.computeOnClient(c -> FarWorld.settled() && c.levelRenderer.hasRenderedAllSections()); i++) context.waitTicks(2);
		context.waitTicks(12);
		say("%s: %s, gl error %s, %s fps, faults '%s'", name, ask(c -> FarWorld.state()), ask(c -> "" + org.lwjgl.opengl.GL11.glGetError()), ask(c -> "" + c.getFps()), ask(c -> String.join(",", dev.nitrogenium.core.Faults.ids())));
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(10);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.hideGui = true;
			NitrogeniumConfig.get().governorEnabled = false;
			NitrogeniumConfig.get().minimap = false;
			NitrogeniumConfig.get().farDistance = 0;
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
			for (int z = 0; z <= 1; z++) for (int x = 0; x <= 1; x++) {
				server.runCommand("tp @a " + (78 + x * 200) + " 140 " + (132 + z * 200) + " 180 45");
				c.waitTicks(80);
				taken();
			}
			// a fast flight at a short distance: nothing may be left out
			c.runOnClient(client -> client.options.renderDistance().set(3));
			c.waitTicks(20);
			server.runCommand("tp @a 600 150 600 0 40");
			c.waitTicks(60);
			for (int i = 0; i < 60; i++) {
				server.runCommand("tp @a 600 150 " + (600 + i * 6) + " 0 40");
				c.waitTicks(3);
			}
			taken();
			say("after a flight: %s", ask(client -> { int holes = 0; for (int z = 596 >> 4; z < 960 >> 4; z++) for (int x = 37; x <= 38; x++) if (!Far.knows(x, z)) holes++; return holes + " holes"; }));
			c.getInput().resizeWindow(960, 432);
			server.runCommand("gamemode creative @a");
			c.runOnClient(client -> {
				client.player.getAbilities().flying = true;
				client.options.cloudRange().set(32);
				client.options.renderDistance().set(3);
				NitrogeniumConfig cfg = NitrogeniumConfig.get();
				cfg.drawBackend = NitrogeniumConfig.DrawBackend.AUTO;
				cfg.autoWay = NitrogeniumConfig.DrawWay.GAME;
				cfg.autoWayFor = dev.nitrogenium.terrain.DrawChoice.device();
			});
			String[][] places = {{"water", "88 74 200 180 22"}, {"water2", "96 95 190 170 35"}, {"land", "150 92 210 -90 22"}, {"land2", "170 78 190 -60 8"}, {"high", "150 189 210 -90 60"}, {"above", "110 330 200 180 55"}};
			for (int mode = 0; mode < 2; mode++) {
				int m = mode;
				set((mode == 2 ? FarProfile.PHONE : FarProfile.MAXIMUM)::apply);
				set(n -> {
					n.shaders.enabled = m > 0;
					if (m > 0) n.shaders.apply(dev.nitrogenium.render.light.LightSettings.Preset.HIGH);
				});
				c.runOnClient(client -> client.levelRenderer.allChanged());
				c.waitTicks(40);
				for (String[] p : places) {
					if (mode == 2 && !p[0].startsWith("water")) continue;
					server.runCommand("tp @a " + p[1]);
					c.runOnClient(client -> client.player.getAbilities().flying = true);
					c.waitTicks(20);
					shot(new String[]{"plain-", "light-", "phone-"}[mode] + p[0]);
				}
			}
		}
		say("end");
	}
}
