package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** Pictures of everything that is laid over one another in a frame. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private void settle() {
		for (int i = 0, same = 0; i < 120 && same < 3; i++) {
			context.waitTicks(5);
			same = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections()) ? same + 1 : 0;
		}
	}

	private void shot(String name) {
		context.waitTicks(10);
		int error = context.computeOnClient(c -> org.lwjgl.opengl.GL11.glGetError());
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
		say("%s: gl error %d", name, error);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(6);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			client.options.bobView().set(false);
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
					"advance_weather false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 6000", "weather clear", "gamemode spectator @a", "tp @a 110 140 84 180 12"}) server.runCommand(s);
			c.waitTicks(80);
			settle();
			for (String s : new String[]{"fill 100 119 60 124 135 84 air", "fill 100 119 60 124 119 84 smooth_stone", "setblock 102 120 72 chest[facing=south]",
					"setblock 105 120 72 chest[facing=south]", "fill 114 120 70 118 123 70 blue_stained_glass", "gamemode creative @a", "tp @a 110 120 84 180 12"}) server.runCommand(s);
			c.waitTicks(60);
			settle();
			server.runCommand("kill @e[type=!player]");
			c.waitTicks(20);
			for (String s : new String[]{"summon pig 108 120 74 {NoAI:1b,Silent:1b}", "summon cow 111 120 74 {NoAI:1b,Silent:1b}", "summon zombie 113 120 74 {NoAI:1b,Silent:1b,ArmorItems:[{},{},{},{}]}",
					"summon item 106 120 76 {Item:{id:\"minecraft:diamond\",count:1},NoGravity:1b}", "clear @a", "item replace entity @a weapon.mainhand with diamond_sword", "item replace entity @a hotbar.3 with grass_block 12"}) server.runCommand(s);
			c.waitTicks(80);
			say("mobs %d, at %s", c.computeOnClient(client -> client.level.getEntityCount()), c.computeOnClient(client -> client.player.blockPosition().toShortString()));
			shot("plain");
			server.runCommand("effect give @e[type=!player] glowing 1000 0 true");
			shot("glowing");
			server.runCommand("effect clear @e[type=!player]");
			shot("no-more");
			// the hand reaches into the wall
			server.runCommand("setblock 110 120 83 stone");
			server.runCommand("setblock 110 121 83 stone");
			shot("wall");
			server.runCommand("fill 110 120 83 110 121 83 air");
			c.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			shot("from-behind");
			c.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			c.runOnClient(client -> client.gui.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
			shot("inventory");
			c.runOnClient(client -> client.gui.setScreen(new net.minecraft.client.gui.screens.PauseScreen(true)));
			shot("menu");
			c.runOnClient(client -> client.gui.setScreen(null));
			c.runOnClient(client -> NitrogeniumConfig.get().renderScale = 0.5);
			shot("half");
			server.runCommand("effect give @e[type=!player] glowing 1000 0 true");
			shot("half-glowing");
			c.runOnClient(client -> NitrogeniumConfig.get().renderScale = 1.0);
			shot("whole-glowing");
			c.runOnClient(client -> client.getWindow().setWindowed(1000, 600));
			shot("other-window");
			c.runOnClient(client -> client.getWindow().setWindowed(854, 480));
			server.runCommand("effect clear @e[type=!player]");
			shot("back");
		}
		c.waitTicks(20);
		shot("title");
		say("end");
	}
}
