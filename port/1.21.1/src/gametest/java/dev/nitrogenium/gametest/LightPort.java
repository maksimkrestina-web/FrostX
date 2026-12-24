package dev.nitrogenium.gametest;

import dev.nitrogenium.gametest.harness.ClientGameTestContext;
import dev.nitrogenium.gametest.harness.TestSingleplayerContext;

import dev.nitrogenium.gametest.harness.*;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.util.Locale;

/** An ordinary scene for a recording of the calls of a frame. */
public class LightPort {
	private ClientGameTestContext context;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private void settle() {
		for (int i = 0, same = 0; i < 120 && same < 3; i++) {
			context.waitTicks(5);
			same = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections()) ? same + 1 : 0;
		}
	}

	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(6);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			NitrogeniumConfig.get().governorEnabled = false;
		});
		try (TestSingleplayerContext world = c.createWorld("nitro-light-7")) {
			TestSingleplayerContext.Server server = world.getServer();
			for (String g : new String[]{"doMobSpawning false", "spawn_mobs false", "doDaylightCycle false", "advance_time false", "doWeatherCycle false", "advance_weather false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 6000", "weather clear", "fill 100 119 60 124 135 84 air", "fill 100 119 60 124 119 84 smooth_stone", "setblock 102 120 72 chest[facing=south]",
					"setblock 105 120 72 chest[facing=south]", "summon pig 108 120 74 {NoAI:1b}", "summon pig 110 120 74 {NoAI:1b}", "summon zombie 112 120 74 {NoAI:1b}", "summon item 106 120 76 {Item:{id:\"minecraft:diamond\",count:1}}",
					"item replace entity @a weapon.mainhand with diamond_sword", "tp @a 110 120 84 180 12"}) server.runCommand(s);
			c.waitTicks(100);
			settle();
			c.waitTicks(20);
			String end = c.computeOnClient(client -> dev.nitrogenium.terrain.Terrain.statistics() + " gl error " + org.lwjgl.opengl.GL11.glGetError());
			say("still: %s", end);
			c.takeScreenshot("trace");
			c.waitTicks(5);
		}
		say("end");
	}
}
