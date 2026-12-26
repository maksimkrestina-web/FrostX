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
			server.runCommand("execute as @a at @s positioned over motion_blocking run tp @s ~ ~ ~ 0 0");
			server.runCommand("gamemode survival @a");
			c.waitTicks(40);
			land("before");
			say("player before: %s", ask(x -> x.player.position() + " " + x.gameMode.getPlayerMode() + " " + x.player.getYRot()));
			show("empty", x -> new FilmScreen(null));
			c.runOnClient(x -> {
				Film.setPoint(x);
				Film.TRACK.clear();
				var p = x.player.position();
				Film.TRACK.set(p.x, p.y + 6, p.z - 12, 0, 20);
				Film.TRACK.set(p.x + 14, p.y + 9, p.z + 4, 60, 18);
				Film.TRACK.set(p.x + 40, p.y + 30, p.z + 40, 130, 14);
				Film.WISH.lines = 720;
				Film.WISH.seconds = 4;
			});
			show("planned", x -> new FilmScreen(null));
			c.runOnClient(x -> { long[] t = {0, x.level.getGameTime()}; Film.shoot(x); });
			long begun = System.nanoTime();
			int was = -1;
			for (int k = 0; k < 4000; k++) {
				c.waitTicks(2);
				int n = c.computeOnClient(x -> Film.done());
				if (n / 10 != was) say("film %s, %d pictures, %.0f s, waits '%s', time %s, %s", ask(x -> "" + Film.state()), n, (System.nanoTime() - begun) / 1e9, ask(x -> Film.waits()), ask(x -> "" + x.level.getGameTime()), ask(x -> FarWorld.state()));
				if (was < 0 && n >= 10) context.takeScreenshot("07-making");
				was = Math.max(was, n / 10);
				if (c.computeOnClient(x -> !Film.busy() && Film.result() != null)) break;
			}
			say("made in %.0f s: %s", (System.nanoTime() - begun) / 1e9, ask(x -> Film.result().getString()));
			c.waitTicks(20);
			shot("after-screen");
			c.runOnClient(x -> {
				try {
					java.nio.file.Files.copy(Film.made(), x.gameDirectory.toPath().resolve("screenshots/film.mp4.png"));
				} catch (Exception e) {
					say("no film: %s", e);
				}
			});
			close();
			c.waitTicks(40);
			say("player after: %s", ask(x -> x.player.position() + " " + x.gameMode.getPlayerMode() + " " + x.player.getYRot() + " scale " + NitrogeniumConfig.get().renderScale + " gui " + x.options.hideGui));
			land("after");
			show("preview-start", x -> { FilmScreen s = new FilmScreen(null); Film.preview(x); return s; });
			c.waitTicks(30);
			shot("preview");
			c.runOnClient(x -> Film.stop(x, false));
			c.waitTicks(30);
			close();
			say("player last: %s", ask(x -> x.player.position() + " " + x.gameMode.getPlayerMode()));
			c.runOnClient(x -> Film.record(x));
			c.getInput().holdKeyFor(x -> x.keyUp, 60);
			shot("recording");
			show("flown", x -> new FilmScreen(null));
			show("pause", x -> new PauseScreen(true));
			close();
		}
		say("end");
	}
}
