package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.far.FarWorld;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** The same picture twice: all of it real, and the far world from a few chunks on. */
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
		for (int i = 0; i < 60; i++) {
			int n = context.computeOnClient(c -> Far.pending());
			if (n >= 0 && n < 2) break;
			context.waitTicks(10);
		}
		say("remembered after %.0f s: %s", (System.nanoTime() - t) / 1e9, ask(c -> Far.state()));
	}

	private void shot(String name) {
		context.waitTicks(4);
		for (int i = 0; i < 200 && !context.computeOnClient(c -> FarWorld.settled() && c.levelRenderer.hasRenderedAllSections()); i++) context.waitTicks(2);
		context.waitTicks(16);
		say("%s: %s, gl error %s", name, ask(c -> FarWorld.state()), ask(c -> "" + org.lwjgl.opengl.GL11.glGetError()));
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
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			NitrogeniumConfig.get().governorEnabled = false;
			NitrogeniumConfig.get().minimap = false;
			FarProfile.MAXIMUM.apply(NitrogeniumConfig.get());
		});
		c.getInput().resizeWindow(427, 240);
		// place, height, turn, pitch
		String[][] places = {{"forest", "60 100 60 180 20"}, {"shore", "88 74 200 180 14"}, {"hill", "-420 112 520 120 18"}};
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"send_command_feedback false", "spawn_mobs false", "advance_time false", "advance_weather false", "random_tick_speed 0"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 3500", "weather clear", "gamemode spectator @a", "kill @e[type=!player]"}) server.runCommand(s);
			for (String[] p : places) {
				c.getInput().resizeWindow(427, 240);
				c.runOnClient(client -> client.options.renderDistance().set(12));
				server.runCommand("tp @a " + p[1]);
				c.waitTicks(100);
				taken();
				server.runCommand("kill @e[type=!player]");
				c.getInput().resizeWindow(1280, 720);
				set(n -> n.farDistance = 64);
				shot(p[0] + "-real");
				for (int rd : new int[]{2, 5}) {
					c.runOnClient(client -> client.options.renderDistance().set(rd));
					c.waitTicks(30);
					shot(p[0] + "-rd" + rd);
				}
				if (p[0].equals("none")) {
					set(n -> { n.shaders.enabled = true; n.shaders.apply(dev.nitrogenium.render.light.LightSettings.Preset.HIGH); });
					c.waitTicks(40);
					shot(p[0] + "-shaders-rd5");
					c.runOnClient(client -> client.options.renderDistance().set(12));
					c.waitTicks(60);
					shot(p[0] + "-shaders-real");
					set(n -> n.shaders.enabled = false);
				}
				if (p[0].equals("shore")) {
					c.runOnClient(client -> client.options.hideGui = false);
					set(n -> { n.minimap = true; n.minimap3d = true; n.minimapSize = 120; });
					c.waitTicks(60);
					shot("minimap");
					set(n -> n.minimap = false);
					c.runOnClient(client -> client.setScreen(new dev.nitrogenium.util.map.FullMapScreen(null)));
					c.waitTicks(60);
					c.takeScreenshot(String.format(Locale.ROOT, "%02d-map", number++));
					c.runOnClient(client -> client.setScreen(null));
					c.runOnClient(client -> client.options.hideGui = true);
					c.waitTicks(10);
				}
			}
		}
		say("end");
	}
}
