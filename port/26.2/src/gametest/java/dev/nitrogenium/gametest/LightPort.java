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
		say("%s: %s, gl error %s", name, ask(c -> FarWorld.state()), ask(c -> "" + (dev.nitrogenium.compat.GlContext.available() ? org.lwjgl.opengl.GL11.glGetError() : -1)));
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	private void land(String name) {
		context.waitTicks(4);
		for (int i = 0; i < 150 && !context.computeOnClient(c -> FarWorld.settled() && c.levelRenderer.hasRenderedAllSections()); i++) context.waitTicks(2);
		context.waitTicks(12);
		shot(name);
	}

	private void show(String name, java.util.function.Function<Minecraft, Screen> what) {
		context.runOnClient(client -> client.gui.setScreen(what.apply(client)));
		context.waitTicks(8);
		shot(name);
	}

	private void close() {
		context.runOnClient(client -> client.gui.setScreen(null));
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
		c.waitFor(client -> client.gui.overlay() == null, 2400);
		c.getInput().resizeWindow(1280, 720);
		c.waitTicks(10);
		set(n -> n.theme = true);
		c.waitTicks(12);
		shot("title");
		show("game-options", client -> new net.minecraft.client.gui.screens.options.OptionsScreen(new TitleScreen(), client.options, false));
		set(n -> n.theme = false);
		c.runOnClient(client -> client.gui.setScreen(new TitleScreen()));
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
			c.waitTicks(100);
			for (int i = 0; i < 60; i++) {
				int n = c.computeOnClient(x -> Far.pending());
				if (n >= 0 && n < 2) break;
				c.waitTicks(10);
			}
			say("remembered: %s", ask(x -> Far.state()));
			c.runOnClient(client -> { if (client.gui.hud.isHidden() != true) client.gui.hud.toggle(); });
			land("near-only");
			c.runOnClient(client -> client.options.renderDistance().set(4));
			c.waitTicks(20);
			land("far");
			set(n -> { n.shaders.enabled = true; n.shaders.apply(dev.nitrogenium.render.light.LightSettings.Preset.HIGH); });
			c.waitTicks(60);
			land("far-light");
			set(n -> n.shaders.enabled = false);
			c.waitTicks(20);
			c.runOnClient(client -> dev.nitrogenium.egg.Effect.start(dev.nitrogenium.egg.Effect.CURSE));
			c.waitTicks(8);
			shot("effect");
			c.runOnClient(client -> { if (client.gui.hud.isHidden() != false) client.gui.hud.toggle(); });
			c.runOnClient(client -> client.gui.setScreen(FarScreen.map(null)));
			c.waitTicks(90);
			shot("map");
			close();
			set(n -> { n.minimap = n.minimap3d = true; n.minimapSize = 120; });
			c.waitTicks(40);
			shot("minimap");
			// things in the hands and around
			for (String s : new String[]{"gamemode survival @a", "effect give @a resistance infinite 4 true", "effect give @a slow_falling infinite 0 true", "effect give @a speed 90 1", "tp @a 150 92 210 -90 25", "give @a diamond_pickaxe", "give @a cobblestone 192", "give @a bread 12", "give @a torch 64",
					"item replace entity @a armor.chest with diamond_chestplate", "item replace entity @a armor.head with iron_helmet"}) server.runCommand(s);
			c.waitTicks(60);
			for (String s : new String[]{"fill 150 90 200 175 90 225 stone", "fill 150 91 200 175 97 225 air", "fill 162 98 200 175 98 225 stone", "setblock 158 91 206 torch", "setblock 158 91 212 chest", "tp @a 154.5 91 212.5 -90 25"}) server.runCommand(s);
			c.runOnClient(client -> {
				Waypoints.addAt(client, "Дом", 190, 95, 205);
				Waypoints.aim(Waypoints.addAt(client, "Шахта", 150, 40, 400));
			});
			set(n -> { n.minimap3d = false; n.infoHud = n.telemetryHud = n.lookAtHud = n.durabilityHud = n.compassBar = n.keysHud = true; });
			c.waitTicks(40);
			shot("panels");
			set(n -> { n.lightOverlay = n.chunkBorders = true; n.infoHud = n.telemetryHud = n.lookAtHud = n.durabilityHud = n.keysHud = n.compassBar = n.minimap = false; });
			server.runCommand("time set 18000");
			c.waitTicks(40);
			shot("dark-places");
			set(n -> n.lightOverlay = n.chunkBorders = false);
			server.runCommand("time set 3500");
			c.waitTicks(5);
			server.runCommand("tellraw @a \"<Steve> База на 120 64 -340\"");
			server.runCommand("tellraw @a \"[Сервер] Перезагрузка\"");
			server.runCommand("tellraw @a \"[Сервер] Перезагрузка\"");
			server.runCommand("tellraw @a \"[Сервер] Перезагрузка\"");
			c.waitTicks(10);
			show("chat-history", client -> new dev.nitrogenium.util.chat.ChatHistoryScreen(null));
			show("waypoints", client -> new dev.nitrogenium.util.map.WaypointScreen(null));
			show("editor", client -> new dev.nitrogenium.gui.hud.HudEditorScreen(null));
			show("gallery", client -> new dev.nitrogenium.util.shots.ScreenshotScreen(null));
			c.waitTicks(20);
			shot("gallery");
			show("utilities", client -> NitrogeniumOptionsScreen.openOn(null, OptionPages.Tab.UTILITIES));
			close();
			set(n -> n.theme = true);
			c.waitTicks(10);
			show("inventory", client -> new InventoryScreen(client.player));
			show("chat", client -> new ChatScreen("", false));
			show("pause", client -> new PauseScreen(true));
			c.runOnClient(client -> MenuScreens.create(MenuType.GENERIC_9x6, client, 0, Component.literal("Большой сундук")));
			c.waitTicks(8);
			shot("chest");
			c.runOnClient(client -> {
				try {
					java.lang.reflect.Method m = Class.forName("dev.nitrogenium.util.inv.ChestSearch").getDeclaredMethod("toggle");
					m.setAccessible(true);
					m.invoke(null);
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}
			});
			c.waitTicks(4);
			c.runOnClient(client -> ((net.minecraft.client.gui.components.EditBox) client.gui.screen().getFocused()).insertText("бул"));
			c.waitTicks(4);
			shot("chest-search");
			close();
			set(n -> n.themePalette = Palette.VIOLET);
			c.waitTicks(12);
			c.runOnClient(client -> MenuScreens.create(MenuType.FURNACE, client, 0, Component.literal("Печь")));
			c.waitTicks(8);
			shot("furnace-violet");
			close();
			shot("hud-violet");
			set(n -> { n.theme = false; n.themePalette = Palette.ICE; });
			c.waitTicks(10);
		}
		c.waitTicks(10);
		c.runOnClient(client -> client.gui.setScreen(new TitleScreen()));
		c.waitTicks(10);
		say("end");
	}
}
