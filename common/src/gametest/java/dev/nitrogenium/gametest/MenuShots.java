package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.OptionPages;
import dev.nitrogenium.render.post.ShaderSettings;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** English pictures of the settings for the project page. */
public class MenuShots implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(client -> {
			client.options.renderDistance().set(8);
			client.options.chunkSectionFadeInTime().set(0.0);
			client.options.menuBackgroundBlurriness().set(0);
			client.options.enableVsync().set(false);
			NitrogeniumConfig.get().telemetryHud = false;
		});
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			var server = world.getServer();
			for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "time set 6000", "weather clear", "gamemode creative @a",
					"place feature minecraft:oak -7 -60 14", "place feature minecraft:birch 11 -60 18", "place feature minecraft:oak 1 -60 20",
					"place feature minecraft:fancy_oak -12 -60 24", "fill 16 -60 16 24 -56 26 stone", "fill 17 -55 17 23 -53 25 stone",
					"fill 17 -52 17 23 -52 25 grass_block", "fill -4 -61 4 4 -61 10 water", "place feature minecraft:oak 14 -60 34",
					"place feature minecraft:birch -18 -60 36", "place feature minecraft:oak -3 -60 34", "tp @a 3 -56 -6 0 14"}) server.runCommand(c);
			context.waitTicks(40);
			context.runOnClient(client -> {
				client.getWindow().setWindowed(1920, 1080);
			});
			context.waitTicks(20);
			context.runOnClient(client -> {
				client.options.guiScale().set(3);
				client.resizeDisplay();
				client.options.hideGui = true;
				client.gui.getChat().clearMessages(true);
			});
			context.waitTicks(60);
			context.takeScreenshot("world");
			for (OptionPages.Tab tab : OptionPages.Tab.values()) {
				context.runOnClient(client -> {
					NitrogeniumConfig.get().advancedMenu = tab != OptionPages.Tab.SIMPLE;
					NitrogeniumConfig.get().shaders.apply(tab == OptionPages.Tab.SHADERS ? ShaderSettings.Preset.HIGH : ShaderSettings.Preset.OFF);
				});
				context.setScreen(() -> NitrogeniumOptionsScreen.openOn(null, tab));
				context.waitTicks(15);
				context.takeScreenshot("menu-" + tab.name().toLowerCase(Locale.ROOT));
				context.setScreen(() -> null);
			}
			context.setScreen(() -> new dev.nitrogenium.bench.BenchmarkScreen(null));
			context.waitTicks(10);
			context.takeScreenshot("menu-benchmark");
			context.setScreen(() -> null);
		}
	}
}
