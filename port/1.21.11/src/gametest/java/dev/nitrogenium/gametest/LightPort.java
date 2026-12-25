package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.far.FarScreen;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.egg.Effect;
import dev.nitrogenium.render.light.LightSettings;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** The far world behind the game's chunks. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private String ask(java.util.function.Function<net.minecraft.client.Minecraft, String> what) {
		return context.computeOnClient(c -> what.apply(c));
	}

	private void set(Consumer<NitrogeniumConfig> what) {
		context.runOnClient(c -> what.accept(NitrogeniumConfig.get()));
	}

	private void taken() {
		long t = System.nanoTime();
		for (int i = 0; i < 40; i++) {
			int n = context.computeOnClient(c -> Far.pending());
			if (n >= 0 && n < 40) break;
			context.waitTicks(10);
		}
		say("remembered after %.0f s: %s", (System.nanoTime() - t) / 1e9, ask(c -> Far.state()));
	}

	private void shot(String name) {
		context.waitTicks(4);
		for (int i = 0; i < 150 && !context.computeOnClient(c -> FarWorld.settled() && c.levelRenderer.hasRenderedAllSections()); i++) context.waitTicks(2);
		context.waitTicks(12);
		say("%s: %s, gl error %s, %s fps, faults '%s'", name, ask(c -> FarWorld.state()), ask(c -> "" + org.lwjgl.opengl.GL11.glGetError()), ask(c -> "" + c.getFps()), ask(c -> String.join(",", dev.nitrogenium.core.Faults.ids())));
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(10);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.hideGui = true;
			NitrogeniumConfig.get().governorEnabled = false;
			NitrogeniumConfig.get().minimap = false;
			NitrogeniumConfig.get().farDistance = 0;
		});
		c.getInput().resizeWindow(427, 240);
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"send_command_feedback false", "spawn_mobs false", "advance_time false", "advance_weather false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 3500", "weather clear", "gamemode spectator @a"}) server.runCommand(s);
			for (int z = 0; z <= 1; z++) for (int x = 0; x <= 1; x++) {
				server.runCommand("tp @a " + (78 + x * 220) + " 140 " + (132 + z * 220) + " 180 45");
				c.waitTicks(80);
				taken();
			}
			c.getInput().resizeWindow(1280, 720);
			c.runOnClient(client -> client.options.renderDistance().set(8));
			set(FarProfile.PHONE::apply);
			set(n -> n.easterEggs = false);
			server.runCommand("gamemode creative @a");
			// the round one
			c.runOnClient(client -> client.options.hideGui = false);
			set(n -> { n.minimap = true; n.minimap3d = true; n.minimapSize = 120; });
			server.runCommand("tp @a 150 80 210 -60 10");
			c.waitTicks(80);
			say("disc %s", ask(client -> dev.nitrogenium.far.FarDisc.state()));
			shot("disc-north");
			set(n -> n.minimapRotate = true);
			server.runCommand("tp @a 78 78 132 40 10");
			c.waitTicks(80);
			shot("disc-turned");
			set(n -> n.minimapZoom = 2);
			c.waitTicks(20);
			shot("disc-near");
			set(n -> { n.minimapZoom = 1; n.minimap = false; });
			c.waitTicks(5);
			say("disc %s", ask(client -> dev.nitrogenium.far.FarDisc.state()));
			// surprises
			server.runCommand("gamemode spectator @a");
			server.runCommand("tp @a 78 110 132 -45 12");
			c.waitTicks(60);
			int[][] when = {{Effect.FLASH, 25}};
			for (int[] e : when) {
				if (e[0] == Effect.FLASH) { server.runCommand("time set 12900"); server.runCommand("tp @a 78 110 132 90 0"); c.waitTicks(40); }
				boolean ok = c.computeOnClient(client -> Effect.start(e[0]));
				c.waitTicks(e[1]);
				c.takeScreenshot(String.format(Locale.ROOT, "%02d-egg%d-%d", number++, e[0], e[1]));
				say("egg %d %s, gl %s", e[0], ok, ask(client -> "" + org.lwjgl.opengl.GL11.glGetError()));
				for (int i = 0; i < 300 && c.computeOnClient(client -> Effect.running()); i++) c.waitTicks(2);
			}
			server.runCommand("time set 4500");
			c.runOnClient(client -> client.setScreen(new dev.nitrogenium.egg.ChoiceScreen(null)));
			c.waitTicks(5);
			c.takeScreenshot(String.format(Locale.ROOT, "%02d-choice", number++));
			c.runOnClient(client -> client.setScreen(null));
			c.runOnClient(client -> { NitrogeniumConfig.get().advancedMenu = true; client.setScreen(new dev.nitrogenium.gui.NitrogeniumOptionsScreen(null)); });
			for (var t : dev.nitrogenium.gui.OptionPages.Tab.values()) { c.runOnClient(client -> { try { var m = dev.nitrogenium.gui.NitrogeniumOptionsScreen.class.getDeclaredMethod("switchTab", dev.nitrogenium.gui.OptionPages.Tab.class); m.setAccessible(true); m.invoke(client.screen, t); } catch (Exception e) { say("tab %s %s", t, e); } }); c.waitTicks(3); }
			for (String[] q : new String[][]{{"FAR", "FAR"}, {"SHADERS", "SHADERS"}, {"UTILITIES", "UTILITIES"}}) {
				c.runOnClient(client -> { try { client.getLanguageManager().setSelected("ru_ru"); var m = dev.nitrogenium.gui.NitrogeniumOptionsScreen.class.getDeclaredMethod("switchTab", dev.nitrogenium.gui.OptionPages.Tab.class); m.setAccessible(true); m.invoke(client.screen, dev.nitrogenium.gui.OptionPages.Tab.valueOf(q[0])); } catch (Exception e) { say("tab %s", e); } });
				c.waitTicks(4);
				for (var e : java.util.List.of("minimap_3d")) say("text %s", ask(client -> net.minecraft.client.resources.language.I18n.get("nitrogenium.option." + e)));
			}
			for (var t : dev.nitrogenium.gui.OptionPages.Tab.values()) for (var o : dev.nitrogenium.gui.OptionPages.entries(t)) { String l = c.computeOnClient(client -> o.label().getString()), d = c.computeOnClient(client -> o.valueText().getString()); if (l.startsWith("nitrogenium.") || d.contains("nitrogenium.")) say("NO TEXT %s = %s", l, d); }
			c.runOnClient(client -> client.setScreen(null));
			// the styles in the real game
			set(n -> n.easterEggs = true);
			set(n -> { n.shaders.enabled = true; n.shaders.apply(LightSettings.Preset.MEDIUM); });
			c.runOnClient(client -> client.options.hideGui = true);
			c.getInput().resizeWindow(1280, 720);
			c.waitTicks(40);
			server.runCommand("tp @a 78 70 132 40 -2");
			set(n -> n.shaders.applyLook(LightSettings.Look.NOON));
			c.runOnClient(client -> client.options.hideGui = true);
			c.waitTicks(30);
			shot("last-noon");
			set(n -> n.shaders.enabled = false);
			c.runOnClient(client -> client.setScreen(FarScreen.map(null)));
			c.waitTicks(120);
			c.takeScreenshot(String.format(Locale.ROOT, "%02d-last-map", number++));
			c.runOnClient(client -> client.setScreen(null));
			say("faults '%s' lighting %s", ask(client -> String.join(",", dev.nitrogenium.core.Faults.ids())), ask(client -> dev.nitrogenium.render.light.Lighting.failure()));
		}
		say("end");
	}
}
