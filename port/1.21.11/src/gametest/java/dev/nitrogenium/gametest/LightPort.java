package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.far.FarScreen;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.film.*;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.OptionPages;
import dev.nitrogenium.gui.theme.Palette;
import dev.nitrogenium.util.map.Waypoints;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;

/** What is new in 3.0, once each, in any version of the game. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private String ask(java.util.function.Function<Minecraft, String> what) {
		return context.computeOnClient(c -> what.apply(c));
	}

	private void set(Consumer<NitrogeniumConfig> what) {
		context.runOnClient(c -> what.accept(NitrogeniumConfig.get()));
	}

	private void shot(String name) {
		say("%s: %s, gl error %s", name, ask(c -> FarWorld.state()), ask(c -> "" + org.lwjgl.opengl.GL11.glGetError()));
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	private void land(String name) {
		context.waitTicks(4);
		for (int i = 0; i < 150 && !context.computeOnClient(c -> FarWorld.settled() && c.levelRenderer.hasRenderedAllSections()); i++) context.waitTicks(2);
		context.waitTicks(12);
		shot(name);
	}

	private void show(String name, java.util.function.Function<Minecraft, Screen> what) {
		context.runOnClient(client -> client.setScreen(what.apply(client)));
		context.waitTicks(8);
		shot(name);
	}

	private void close() {
		context.runOnClient(client -> client.setScreen(null));
		context.waitTicks(3);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(8);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.guiScale().set(2);
			NitrogeniumConfig n = NitrogeniumConfig.get();
			FarProfile.MAXIMUM.apply(n);
			n.renderScale = 0.4;
			n.shaders.enabled = true;
			n.governorEnabled = false;
			n.minimap = false;
			n.farDistance = 64;
			n.farHaze = NitrogeniumConfig.FarHaze.NORMAL;
			client.getLanguageManager().setSelected("ru_ru");
			client.options.languageCode = "ru_ru";
			client.reloadResourcePacks();
		});
		c.waitTicks(20);
		c.waitFor(client -> client.getOverlay() == null, 2400);
		c.getInput().resizeWindow(1280, 720);
		c.waitTicks(10);
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String s : new String[]{"gamerule send_command_feedback false", "gamerule spawn_mobs false", "gamerule advance_weather false",
					"time set 3500", "weather clear", "gamemode spectator @a", "tp @a -270 125 370 0 14"}) server.runCommand(s);
			c.waitTicks(200);
			server.runCommand("execute positioned over motion_blocking run fill -274 ~2 374 -262 ~2 386 grass_block");
			for (int k = 0; k < 6; k++) server.runCommand("execute positioned " + (-272 + k * 2) + " 0 380 positioned over motion_blocking run summon cow ~ ~ ~");
			c.runOnClient(x -> { x.options.hideGui = false; x.options.framerateLimit().set(260); });
			String[][] places = {{"valley", "-270 125 370 0 14"}, {"low", "-262 84 366 -30 6"}, {"far", "-420 130 520 120 10"}};
			for (String[] p : places) {
				server.runCommand("tp @a " + p[1]);
				c.waitTicks(60);
				for (int way = 0; way < 4; way++) {
					int w = way;
					set(n -> { n.renderScale = w == 0 ? 1.0 : w == 3 ? 0.3 : 0.4; n.shaders.smartScale = w != 1; });
					c.waitTicks(20);
					for (int i = 0; i < 150 && !c.computeOnClient(x -> FarWorld.settled() && x.levelRenderer.hasRenderedAllSections()); i++) c.waitTicks(2);
					c.waitTicks(70);
					shot(p[0] + "-" + new String[]{"full", "old40", "new40", "new30"}[w]);
				}
			}
			// walking and turning, a creature that runs across, the hand
			set(n -> { n.renderScale = 0.4; n.shaders.smartScale = true; });
			server.runCommand("gamemode creative @a");
			server.runCommand("give @a diamond_sword");
			server.runCommand("execute as @a at @s positioned over motion_blocking run tp @s ~ ~ ~ 0 5");
			server.runCommand("tp @a -270 100 370 0 10");
			server.runCommand("execute as @a at @s positioned over motion_blocking run tp @s ~ ~ ~ 0 5");
			c.waitTicks(80);
			shot("hand");
			for (int k = 0; k < 40; k++) {
				float yaw = k * 1.5f;
				c.runOnClient(x -> { x.player.setYRot(yaw); x.player.yRotO = yaw; });
				c.waitTicks(1);
				if (k == 25) shot("turning");
			}
			shot("stopped");
			c.getInput().holdKeyFor(x -> x.keyUp, 25);
			shot("walked");
			set(n -> n.shaders.smoothEdges = false);
			c.waitTicks(20);
			shot("not-averaged");
			set(n -> { n.shaders.smoothEdges = true; n.upscaleFilter = NitrogeniumConfig.UpscaleFilter.NEAREST; });
			c.waitTicks(20);
			shot("pixels");
			set(n -> { n.upscaleFilter = NitrogeniumConfig.UpscaleFilter.BILINEAR; n.shaders.enabled = false; });
			c.waitTicks(60);
			shot("no-shaders");
			say("failure: %s", ask(x -> "" + dev.nitrogenium.render.light.Lighting.failure()));
		}
		say("end");
	}
}
