package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.far.FarScreen;
import dev.nitrogenium.far.FarWorld;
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
		set(n -> n.theme = true);
		c.waitTicks(12);
		shot("title");
		show("game-options", client -> new net.minecraft.client.gui.screens.options.OptionsScreen(new TitleScreen(), client.options));
		set(n -> n.theme = false);
		c.runOnClient(client -> client.setScreen(new TitleScreen()));
		c.waitTicks(10);
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String s : new String[]{"gamerule send_command_feedback false", "gamerule spawn_mobs false", "gamerule advance_time false", "gamerule advance_weather false", "gamerule sendCommandFeedback false", "gamerule doMobSpawning false",
					"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "time set 3500", "weather clear", "gamemode spectator @a", "tp @a -420 112 520 120 18"}) server.runCommand(s);
			c.runOnClient(client -> client.options.renderDistance().set(12));
			for (int[] p : new int[][]{{-420, 520}, {-120, 520}, {-420, 220}, {-120, 220}}) {
				server.runCommand("tp @a " + p[0] + " 112 " + p[1] + " 120 18");
				c.waitTicks(100);
				for (int i = 0; i < 60; i++) {
					int n = c.computeOnClient(x -> Far.pending());
					if (n >= 0 && n < 2) break;
					c.waitTicks(10);
				}
			}
			say("remembered: %s", ask(x -> Far.state()));
			c.runOnClient(client -> client.options.hideGui = true);
			server.runCommand("tp @a -270 125 370 0 14");
			c.runOnClient(client -> client.options.renderDistance().set(4));
			set(n -> { FarProfile.MAXIMUM.apply(n); n.farMemory = 24; n.minimap = true; n.minimap3d = true; });
			c.waitTicks(200);
			for (int k = 0; k < 48; k++) {
				float yaw = k * 45f;
				c.runOnClient(client -> { client.player.setYRot(yaw); client.player.yRotO = yaw; });
				c.waitTicks(3);
				say("turn %d: %s", k, ask(x -> FarWorld.state()));
				if (k == 20 || k == 24 || k == 36 || k == 40) context.takeScreenshot("turn-" + k);
			}
			land("turned");
			set(n -> n.farMemory = 0);
			c.waitTicks(100);
			land("roomy");
			// leaves close by, the picture of a screenshot
			c.runOnClient(client -> { client.options.renderDistance().set(8); client.options.hideGui = false; });
			set(n -> { n.minimap = false; n.farDistance = 0; });
			server.runCommand("fill -272 200 378 -268 200 382 oak_leaves[persistent=true]");
			server.runCommand("fill -272 201 378 -268 203 382 oak_leaves[persistent=true]");
			server.runCommand("tp @a -269.5 201 373 0 0");
			c.waitTicks(60);
			land("leaves");
			set(n -> n.leavesCulling = false);
			c.runOnClient(client -> client.levelRenderer.allChanged());
			c.waitTicks(40);
			land("leaves-all");
			c.runOnClient(client -> net.minecraft.client.Screenshot.grab(client.gameDirectory, client.getMainRenderTarget(), x -> { }));
			c.waitTicks(40);
			shot("preview");
			try { Thread.sleep(6000); } catch (InterruptedException e) { }
			c.waitTicks(100);
			shot("preview-gone");
			try { Thread.sleep(3000); } catch (InterruptedException e) { }
			c.waitTicks(20);
			shot("preview-gone2");
		}
		say("end");
	}
}
