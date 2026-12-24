package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.region.SunShadows;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** The built-in shaders in a few places. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private TestServerContext server;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private void run(String... commands) {
		for (String c : commands) server.runCommand(c);
	}

	private void light(boolean on) {
		context.runOnClient(c -> NitrogeniumConfig.get().shaders.enabled = on);
		context.waitTicks(3);
	}

	/** Until the server has sent what it is going to send and all of it is drawn. */
	private void settle() {
		context.waitTicks(10);
		for (int i = 0, same = 0, last = -1; i < 240 && same < 8; i++) {
			context.waitTicks(4);
			int now = context.computeOnClient(c -> c.level == null ? -2 : c.level.getChunkSource().getLoadedChunksCount());
			same = now == last && context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections()) ? same + 1 : 0;
			last = now;
		}
	}

	private void shot(String name) {
		context.waitTicks(16);
		context.takeScreenshot("l-" + name);
		say("%s: %s", name, context.computeOnClient(c -> "running " + Lighting.running() + " finished " + Lighting.finished() + " failure " + Lighting.failure() + " obstacle " + Lighting.obstacle()
				+ " patched " + Lighting.patchedCount() + " maps " + SunShadows.maps() + " shadow draws " + SunShadows.drawCalls() + " fps " + c.getFps() + " gl error " + org.lwjgl.opengl.GL11.glGetError()));
	}

	private void at(String name, int time, String where) {
		light(false);
		run("time set " + time, "tp @a " + where);
		settle();
		light(true);
		settle();
		shot(name);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(9);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.menuBackgroundBlurriness().set(0);
			client.options.pauseOnLostFocus = false;
			client.options.hideGui = true;
			client.options.chunkSectionFadeInTime().set(0.0);
			NitrogeniumConfig.get().governorEnabled = false;
			LightSettings s = NitrogeniumConfig.get().shaders;
			s.apply(LightSettings.Preset.HIGH);
			s.autoReduce = false;
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(false);
		}).create()) {
			server = world.getServer();
			for (String g : new String[]{"sendCommandFeedback false", "send_command_feedback false", "doMobSpawning false", "spawn_mobs false", "doDaylightCycle false", "advance_time false", "doWeatherCycle false",
					"advance_weather false", "randomTickSpeed 0", "random_tick_speed 0"}) server.runCommand("gamerule " + g);
			run("weather clear", "gamemode spectator @a", "kill @e[type=!player]");
			at("river-set", 12350, "56.5 64 65.5 100 5");
			light(false);
			settle();
			shot("river-set-off");
			at("river", 3500, "19.5 63 50.5 318 5");
			at("sky", 5000, "224.5 75 160.5 20 -22");
			at("night", 18000, "224.5 75 160.5 0 0");
			light(false);
			run("time set 3000", "tp @a 112 121 103 0 12", "fill 100 119 100 124 119 124 grass_block", "fill 100 120 100 124 126 124 air");
			settle();
			run("fill 104 120 113 104 122 118 oak_log", "fill 102 123 112 106 125 119 oak_leaves", "setblock 106 120 108 torch", "setblock 118 120 108 soul_lantern", "setblock 117 120 111 glass",
					"setblock 116 120 111 blue_stained_glass", "setblock 114 120 107 poppy", "setblock 110 120 107 dandelion", "setblock 113 120 112 chest", "setblock 109 120 112 oak_sign",
					"fill 119 119 112 123 119 118 water", "summon cow 109 120 109 {NoAI:1b}", "summon creeper 112 120 110 {NoAI:1b}", "summon enderman 115 120 110 {NoAI:1b}", "summon item 111 120 106 {Item:{id:\"minecraft:diamond_sword\",count:1}}",
					"gamemode creative @a", "item replace entity @a weapon.mainhand with torch", "tp @a 112 120 103 0 12");
			light(true);
			settle();
			shot("things");
			run("time set 18000");
			shot("things-night");
			run("time set 3000", "weather rain");
			context.waitTicks(80);
			shot("things-rain");
			run("weather clear", "setblock 112 121 107 gold_block");
			shot("changed");
			run("gamemode spectator @a", "execute in the_nether run fill 0 60 0 16 100 16 air");
			at("nether", 3000, "0 0 0");
			light(false);
			run("execute in the_nether run tp @a 8 90 8 40 20");
			settle();
			light(true);
			settle();
			shot("nether");
			light(false);
			run("execute in the_end run tp @a 60 80 0 90 20");
			settle();
			light(true);
			settle();
			shot("end");
			run("execute in overworld run tp @a 110 124 100 20 16");
			settle();
			shot("back");
			// the way of drawing changes while the shaders run
			c.runOnClient(client -> NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.VANILLA);
			settle();
			shot("game-draws");
			c.runOnClient(client -> NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.REGIONS);
			settle();
			shot("regions");
		}
		say("end");
	}
}
