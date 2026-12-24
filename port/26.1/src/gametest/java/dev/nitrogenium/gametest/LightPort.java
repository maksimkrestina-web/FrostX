package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.terrain.Terrain;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Locale;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** The engine's picture against the game's own, from many places. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	/** Until the server has sent what it is going to send. */
	private void arrive() {
		for (int i = 0, same = 0, last = -1; i < 240 && same < 8; i++) {
			context.waitTicks(5);
			int now = context.computeOnClient(c -> c.level == null ? -2 : c.level.getChunkSource().getLoadedChunksCount());
			same = now == last ? same + 1 : 0;
			last = now;
		}
	}

	private void settle() {
		for (int i = 0, same = 0; i < 120 && same < 3; i++) {
			context.waitTicks(5);
			same = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections()) ? same + 1 : 0;
		}
	}

	private static double[] diff(Path a, Path b) {
		try {
			BufferedImage x = ImageIO.read(a.toFile()), y = ImageIO.read(b.toFile());
			long sum = 0, big = 0, n = (long) x.getWidth() * x.getHeight();
			for (int j = 0; j < x.getHeight(); j++) for (int i = 0; i < x.getWidth(); i++) {
				int p = x.getRGB(i, j), q = y.getRGB(i, j), d = 0;
				for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs((p >> s & 255) - (q >> s & 255)));
				sum += d;
				if (d > 24) big++;
			}
			return new double[]{100.0 * big / n, (double) sum / n};
		} catch (java.io.IOException e) {
			throw new AssertionError(e);
		}
	}

	private void place(TestServerContext server, String name, String... commands) {
		for (String c : commands) server.runCommand(c);
		context.waitTicks(20);
		arrive();
		Path[] shot = new Path[3];
		String[] state = new String[3];
		NitrogeniumConfig.DrawBackend[] all = {NitrogeniumConfig.DrawBackend.AUTO, NitrogeniumConfig.DrawBackend.REGIONS, NitrogeniumConfig.DrawBackend.VANILLA};
		for (int i = 0; i < 3; i++) {
			NitrogeniumConfig.DrawBackend b = all[i];
			context.runOnClient(c -> NitrogeniumConfig.get().drawBackend = b);
			context.waitTicks(3);
			settle();
			context.waitTicks(10);
			state[i] = context.computeOnClient(c -> (Terrain.active() ? "engine " : "game ") + Terrain.statistics() + " gl error " + org.lwjgl.opengl.GL11.glGetError());
			shot[i] = context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s-%s", number, name, b.name().toLowerCase(Locale.ROOT)));
		}
		number++;
		double[] one = diff(shot[0], shot[2]), many = diff(shot[1], shot[2]);
		say("%s: against the game %.3f%% (mean %.2f), region by region %.3f%% (mean %.2f)", name, one[0], one[1], many[0], many[1]);
		for (String s : state) say("   %s", s);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(8);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.menuBackgroundBlurriness().set(0);
			client.options.pauseOnLostFocus = false;
			client.options.hideGui = true;
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			client.options.chunkSectionFadeInTime().set(0.0);
			NitrogeniumConfig.get().governorEnabled = false;
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(false);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"sendCommandFeedback false", "send_command_feedback false", "doMobSpawning false", "spawn_mobs false", "doDaylightCycle false", "advance_time false", "doWeatherCycle false",
					"advance_weather false", "randomTickSpeed 0", "random_tick_speed 0"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 6000", "weather clear", "gamemode spectator @a", "tp @a 110 124 100 200 16"}) server.runCommand(s);
			c.waitTicks(100);
			settle();
			server.runCommand("kill @e[type=!player]");
			c.waitTicks(10);
			place(server, "hills", "tp @a 110 124 100 200 16");
			place(server, "river", "tp @a 19.5 63 50.5 318 5");
			place(server, "above", "tp @a 110 190 100 30 70");
			place(server, "glass", "fill 100 119 60 120 135 80 air", "fill 100 119 60 120 119 80 stone", "fill 102 120 62 118 120 78 water", "fill 104 122 64 108 126 68 glass", "fill 110 122 64 114 126 68 blue_stained_glass",
					"fill 110 122 70 114 126 74 slime_block", "fill 104 122 70 108 126 74 oak_leaves", "setblock 103 121 63 chest", "setblock 117 121 63 oak_sign", "fill 101 120 61 119 121 61 lava", "tp @a 118 131 84 140 30");
			place(server, "in-water", "fill 100 110 60 120 119 80 water", "tp @a 110 114 70 40 5");
			place(server, "dug", "fill 110 122 64 114 126 68 air", "fill 104 122 64 106 126 68 cactus", "setblock 108 123 68 torch", "tp @a 118 131 84 140 30");
			place(server, "cave", "fill 60 40 60 90 52 90 stone", "fill 62 42 62 88 50 88 air", "setblock 70 42 70 glowstone", "fill 75 42 62 75 50 80 glass", "tp @a 64 46 64 315 5");
			// things that stand still: chests, signs, beds, heads...
			place(server, "still", "fill 100 119 60 124 135 84 air", "fill 100 119 60 124 119 84 smooth_stone", "setblock 102 120 72 chest[facing=south]", "setblock 105 120 72 chest[facing=south,type=left]",
					"setblock 104 120 72 chest[facing=south,type=right]", "setblock 107 120 72 trapped_chest[facing=east]", "setblock 109 120 72 ender_chest[facing=south]", "setblock 111 120 72 shulker_box[facing=up]",
					"setblock 113 120 72 red_shulker_box[facing=south]", "setblock 115 120 72 decorated_pot[facing=south]", "setblock 117 120 72 lectern[facing=south,has_book=true]",
					"setblock 102 120 75 oak_sign[rotation=0]{front_text:{messages:[\"Nitrogenium\",\"second line\",\"3\",\"iiii\"]}}",
					"setblock 102 120 75 oak_sign[rotation=0]{front_text:{messages:['\"Nitrogenium\"','\"second line\"','\"3\"','\"iiii\"']}}",
					"setblock 104 120 75 spruce_sign[rotation=1]{front_text:{messages:[\"glowing\",\"red\",\"\",\"end\"],color:\"red\",has_glowing_text:1b}}",
					"setblock 104 120 75 spruce_sign[rotation=1]{front_text:{messages:['\"glowing\"','\"red\"','\"\"','\"end\"'],color:\"red\",has_glowing_text:1b}}",
					"setblock 106 122 75 stone", "setblock 106 121 75 oak_hanging_sign[rotation=0]", "setblock 108 120 75 skeleton_skull[rotation=2]", "setblock 109 120 75 wither_skeleton_skull[rotation=0]",
					"setblock 110 120 75 zombie_head[rotation=15]", "setblock 111 120 75 creeper_head[rotation=0]", "setblock 112 120 75 dragon_head[rotation=0]", "setblock 114 120 75 piglin_head[rotation=1]",
					"setblock 116 120 76 red_bed[facing=west,part=foot]", "setblock 115 120 76 red_bed[facing=west,part=head]", "setblock 103 120 78 torch", "tp @a 110 123 84 180 22");
			int still = context.computeOnClient(k -> dev.nitrogenium.render.still.StillModels.shown());
			say("standing still: %d", still);
			// no occlusion inside a block for spectators
			place(server, "inside", "tp @a 64 38 64 315 5");
			place(server, "nether", "execute in the_nether run tp @a 8 90 8 40 20", "execute in the_nether run fill 0 60 0 16 100 16 air");
			place(server, "end", "execute in the_end run tp @a 60 80 0 90 20");
			place(server, "back", "execute in overworld run tp @a 110 124 100 20 16");
			// changes are shown soon
			c.runOnClient(client -> NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.AUTO);
			c.waitTicks(20);
			settle();
			Path before = c.takeScreenshot("90-before");
			server.runCommand("fill 100 118 105 110 128 110 gold_block");
			c.waitTicks(6);
			Path after = c.takeScreenshot("91-after-change");
			say("a wall appears: %.2f%% of the picture changed", diff(before, after)[0]);
			// fading in
			c.runOnClient(client -> client.options.chunkSectionFadeInTime().set(2.0));
			c.waitTicks(1);
			server.runCommand("tp @a 800 150 800 20 16");
			c.waitTicks(30);
			c.takeScreenshot("92-fading");
			arrive();
			settle();
			c.waitTicks(60);
			String end = c.computeOnClient(client -> Terrain.statistics() + " gl error " + org.lwjgl.opengl.GL11.glGetError());
			say("faded in: %s", end);
			c.takeScreenshot("93-faded");
		}
		say("end");
	}
}
