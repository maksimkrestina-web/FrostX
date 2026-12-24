package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.terrain.DrawChoice;
import dev.nitrogenium.terrain.Terrain;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;

/** The maps in different biomes, the ways of drawing against each other, the choice among them, the report. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private void settle() {
		for (int i = 0, same = 0; i < 160 && same < 4; i++) {
			context.waitTicks(5);
			same = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections()) ? same + 1 : 0;
		}
	}

	private Path shot(String name) {
		return context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	private static double diff(Path a, Path b) {
		try {
			BufferedImage x = ImageIO.read(a.toFile()), y = ImageIO.read(b.toFile());
			long big = 0;
			for (int j = 0; j < x.getHeight(); j++) for (int i = 0; i < x.getWidth(); i++) {
				int p = x.getRGB(i, j), q = y.getRGB(i, j), d = 0;
				for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs((p >> s & 255) - (q >> s & 255)));
				if (d > 24) big++;
			}
			return 100.0 * big / x.getWidth() / x.getHeight();
		} catch (java.io.IOException e) {
			throw new AssertionError(e);
		}
	}

	private void way(NitrogeniumConfig.DrawWay w) {
		context.runOnClient(c -> {
			NitrogeniumConfig.get().autoWay = w;
			NitrogeniumConfig.get().autoWayFor = DrawChoice.device();
		});
		context.waitTicks(5);
		settle();
		context.waitTicks(10);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(10);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			client.options.chunkSectionFadeInTime().set(0.0);
			NitrogeniumConfig.get().governorEnabled = false;
			NitrogeniumConfig.get().minimap = true;
			NitrogeniumConfig.get().minimapSize = 160;
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"send_command_feedback false", "spawn_mobs false", "advance_time false", "advance_weather false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 6000", "weather clear", "gamemode spectator @a"}) server.runCommand(s);
			String[] biomes = {"river", "swamp", "jungle", "desert", "badlands", "cherry_grove", "snowy_plains", "flower_forest"};
			for (String b : biomes) {
				BlockPos[] at = new BlockPos[1];
				server.runOnServer(s -> {
					var f = s.overworld().findClosestBiome3d(h -> h.unwrapKey().map(k -> k.identifier().getPath().equals(b)).orElse(false), new BlockPos(110, 90, 100), 6400, 32, 64);
					at[0] = f == null ? null : f.getFirst();
				});
				if (at[0] == null) {
					say("%s: none", b);
					continue;
				}
				server.runCommand("tp @a " + at[0].getX() + ".5 130 " + at[0].getZ() + ".5 180 45");
				c.waitTicks(60);
				settle();
				c.waitTicks(60);
				shot(b);
				c.runOnClient(client -> NitrogeniumConfig.get().minimapZoom = 4);
				c.waitTicks(5);
				shot(b + "-zoom");
				c.runOnClient(client -> NitrogeniumConfig.get().minimapZoom = 1);
				c.runOnClient(client -> client.setScreen(new dev.nitrogenium.util.map.FullMapScreen(null)));
				c.waitTicks(40);
				shot(b + "-map");
				c.runOnClient(client -> client.setScreen(null));
				c.waitTicks(2);
			}
			server.runCommand("execute in the_nether run tp @a 8 70 8 40 20");
			c.waitTicks(100);
			settle();
			c.waitTicks(80);
			shot("nether");
			server.runCommand("execute in overworld run tp @a 110 124 100 200 16");
			c.waitTicks(60);
			settle();
			c.runOnClient(client -> client.options.hideGui = true);
			way(NitrogeniumConfig.DrawWay.GAME);
			Path game = shot("way-game");
			for (NitrogeniumConfig.DrawWay w : new NitrogeniumConfig.DrawWay[]{NitrogeniumConfig.DrawWay.ALL, NitrogeniumConfig.DrawWay.REGIONS, NitrogeniumConfig.DrawWay.SINGLE}) {
				way(w);
				Path p = shot("way-" + w.name().toLowerCase(Locale.ROOT));
				String state = c.computeOnClient(client -> Terrain.statistics() + " gl error " + org.lwjgl.opengl.GL11.glGetError());
				say("%s: differs from the game %.3f%%, %s", w, diff(p, game), state);
			}
			c.runOnClient(client -> client.options.hideGui = false);
			c.runOnClient(client -> client.setScreen(new dev.nitrogenium.bench.ChoiceScreen(null)));
			c.waitTicks(5);
			shot("choice");
			server.runCommand("setblock 110 123 100 stone");
			server.runCommand("gamemode creative @a");
			server.runCommand("tp @a 110.5 124 100.5 200 16");
			c.runOnClient(client -> client.setScreen(null));
			c.waitTicks(30);
			c.runOnClient(dev.nitrogenium.bench.Benchmark::startChoice);
			for (int i = 0; i < 400 && c.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.running()); i++) c.waitTicks(10);
			String kept = c.computeOnClient(client -> NitrogeniumConfig.get().autoWay + " measured " + DrawChoice.measured() + " running " + dev.nitrogenium.bench.Benchmark.running());
			say("chosen: %s", kept);
			c.waitTicks(20);
			shot("chosen");
			String report = c.computeOnClient(client -> dev.nitrogenium.core.Report.text(client));
			say("report of %d characters", report.length());
			for (String l : report.substring(0, Math.min(2600, report.length())).split("\n")) System.out.println("[Light] | " + l);
			c.runOnClient(client -> client.setScreen(new dev.nitrogenium.gui.NitrogeniumOptionsScreen(null)));
			c.waitTicks(10);
			shot("settings");
		}
		say("end");
	}
}
