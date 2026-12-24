package dev.nitrogenium.gametest;

import dev.nitrogenium.gametest.harness.ClientGameTestContext;
import dev.nitrogenium.gametest.harness.TestSingleplayerContext;

import dev.nitrogenium.gametest.harness.*;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.util.Locale;

/** The interface in many states. */
public class LightPort {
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
		context.waitTicks(8);
		int error = context.computeOnClient(c -> org.lwjgl.opengl.GL11.glGetError());
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
		say("%s: gl error %d", name, error);
	}

	private void screen(java.util.function.Function<net.minecraft.client.Minecraft, net.minecraft.client.gui.screens.Screen> s, String name) {
		context.runOnClient(c -> c.setScreen(s.apply(c)));
		shot(name);
		context.runOnClient(c -> c.setScreen(null));
	}

	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(4);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			client.options.bobView().set(false);
			client.options.attackIndicator().set(net.minecraft.client.AttackIndicatorStatus.HOTBAR);
			NitrogeniumConfig.get().governorEnabled = false;
		});
		try (TestSingleplayerContext world = c.createWorld("nitro-light-7")) {
			TestSingleplayerContext.Server server = world.getServer();
			for (String g : new String[]{"sendCommandFeedback false", "doMobSpawning false", "doDaylightCycle false", "doWeatherCycle false", "naturalRegeneration false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 6000", "weather clear", "gamemode spectator @a", "tp @a 110 130 84 180 0"}) server.runCommand(s);
			c.waitTicks(60);
			for (String s : new String[]{"fill 100 119 74 120 135 94 stone", "fill 101 120 80 119 134 93 air", "fill 101 120 80 119 134 80 light_gray_concrete", "tp @a 110.5 120 84.5 180 0", "gamemode survival @a", "kill @e[type=!player]"}) server.runCommand(s);
			c.waitTicks(60);
			settle();
			String[] things = {"diamond_sword", "bow", "cobblestone 64", "oak_log 17", "bread 12", "iron_pickaxe[damage=100]", "water_bucket", "chest 3", "glass_pane 40"};
			for (int i = 0; i < 9; i++) server.runCommand("item replace entity @a hotbar." + i + " with " + things[i]);
			c.waitTicks(60);
			shot("plain");
			for (String s : new String[]{"damage @p 5", "xp add @a 37 levels", "xp add @a 60 points", "item replace entity @a armor.chest with diamond_chestplate", "item replace entity @a armor.head with iron_helmet",
					"item replace entity @a weapon.offhand with torch 32"}) server.runCommand(s);
			c.waitTicks(60);
			shot("hurt");
			server.runCommand("effect give @a absorption 1000 1 true");
			server.runCommand("effect give @a health_boost 1000 3 true");
			shot("more-hearts");
			server.runCommand("effect give @a poison 1000 0 true");
			c.waitTicks(3);
			shot("poison");
			server.runCommand("effect clear @a");
			server.runCommand("effect give @a hunger 1000 0 true");
			server.runCommand("effect give @a speed 1000 1");
			server.runCommand("effect give @a night_vision 1000 0");
			server.runCommand("effect give @a slowness 1000 0");
			shot("effects");
			server.runCommand("effect clear @a");
			server.runCommand("title @a times 0 1000 0");
			server.runCommand("title @a subtitle {\"text\":\"below\",\"color\":\"gold\"}");
			server.runCommand("title @a title {\"text\":\"Title\",\"bold\":true}");
			server.runCommand("title @a actionbar {\"text\":\"action\",\"color\":\"red\"}");
			server.runCommand("tellraw @a [\"chat \",{\"text\":\"green\",\"color\":\"green\"},{\"text\":\" strike\",\"strikethrough\":true},{\"text\":\" under\",\"underlined\":true},{\"text\":\" \u041f\u0440\u0438\u0432\u0435\u0442 \u4f60\u597d\",\"italic\":true}]");
			server.runCommand("bossbar add a \"Boss\"");
			server.runCommand("bossbar set a players @a");
			server.runCommand("bossbar set a style notched_10");
			server.runCommand("bossbar set a value 60");
			server.runCommand("scoreboard objectives add s dummy \"Scores\"");
			server.runCommand("scoreboard players set One s 5");
			server.runCommand("scoreboard players set Two s 12");
			server.runCommand("scoreboard objectives setdisplay sidebar s");
			shot("texts");
			server.runCommand("title @a clear");
			server.runCommand("bossbar remove a");
			server.runCommand("scoreboard objectives remove s");
			server.runCommand("fill 101 120 82 119 124 93 water");
			c.waitTicks(80);
			shot("under-water");
			server.runCommand("fill 101 120 82 119 124 93 air");
			server.runCommand("item replace entity @a armor.head with carved_pumpkin");
			shot("pumpkin");
			server.runCommand("item replace entity @a armor.head with air");
			screen(client -> new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player), "inventory");
			screen(client -> new net.minecraft.client.gui.screens.ChatScreen("/time set "), "chat");
			screen(client -> new net.minecraft.client.gui.screens.PauseScreen(true), "pause");
			screen(client -> new net.minecraft.client.gui.screens.options.OptionsScreen(new net.minecraft.client.gui.screens.PauseScreen(true), client.options), "options");
			server.runCommand("gamemode creative @a");
			c.waitTicks(10);
			screen(client -> new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(client.player, client.player.connection.enabledFeatures(), true), "creative");
			c.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
			shot("front");
			c.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
			server.runCommand("gamemode survival @a");
			server.runCommand("summon horse 110.5 120 86.5 {Tame:1b,NoAI:1b,SaddleItem:{id:\"minecraft:saddle\",count:1},Silent:1b,Rotation:[180f,0f]}");
			c.waitTicks(10);
			server.runCommand("ride @p mount @e[type=horse,limit=1]");
			c.waitTicks(20);
			shot("riding");
		}
		c.waitTicks(20);
		shot("title-screen");
		say("end");
	}
}
