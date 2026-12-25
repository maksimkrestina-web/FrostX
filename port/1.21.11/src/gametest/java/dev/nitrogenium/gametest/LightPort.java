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
			c.runOnClient(client -> client.options.renderDistance().set(8));
			set(n -> { n.farDistance = 0; n.governorEnabled = false; n.easterEggs = false; });
			c.waitTicks(40);
			say("cores %d; %s", Runtime.getRuntime().availableProcessors(), ask(client -> dev.nitrogenium.cpu.threading.SmartThreads.state()));
			// a phone has twice as many cores as threads for this; here: 4 cores, 2 threads
			boolean phone = true;
			c.runOnClient(client -> { try { var f = dev.nitrogenium.cpu.threading.ThreadBudget.class.getDeclaredField("forced"); f.setAccessible(true); f.setInt(null, 2); } catch (Exception e) { say("cannot force: %s", e); } });
			c.runOnClient(client -> client.options.framerateLimit().set(10));
			c.waitTicks(40);
			// kinds: fixed pool of 1, 2, 3 threads with 2 builders; 4: smart; 5: as it was
			String[] names = {"pool 1", "pool 2", "pool 3", "smart", "before"};
			double[][] land = new double[5][4], around = new double[5][4];
			int place = 0;
			for (int round = 0; round < 4; round++) for (int q = 0; q < 5; q++) {
				int kind = round % 2 == 0 ? q : 4 - q;
				set(n -> n.smartThreads = kind == 3);
				c.waitTicks(3);
				if (kind != 3) c.runOnClient(client -> { try { var m = dev.nitrogenium.cpu.threading.SmartThreads.class.getDeclaredMethod("hand", int.class, int.class); m.setAccessible(true); m.invoke(null, kind == 4 ? 2 : kind + 1, 2); } catch (Exception e) { say("hand %s", e); } });
				int bx = 20000 + place++ * 3000, bz = -8000;
				server.runCommand("tp @a " + bx + " 140 " + bz + " -90 25");
				long t = System.nanoTime();
				double got = -1;
				for (int k = 0; k < 900 && got < 0; k++) {
					c.waitTicks(1);
					double at = (System.nanoTime() - t) / 1e9;
					if (at > 1 && c.computeOnClient(client -> client.level.getChunkSource().getLoadedChunksCount()) >= 225) got = at;
				}
				t = System.nanoTime();
				long chunks = 0;
				int n = 0;
				String mid = "";
				while (System.nanoTime() - t < 9_000_000_000L) {
					double at = (System.nanoTime() - t) / 1e9;
					server.runCommand("tp @a " + String.format(Locale.ROOT, "%.2f", bx + at * 25) + " 140 " + bz + " -90 25");
					c.waitTicks(1);
					if (at > 4) { chunks += c.computeOnClient(client -> client.level.getChunkSource().getLoadedChunksCount()); n++; }
					if (at > 6 && mid.isEmpty()) mid = ask(client -> dev.nitrogenium.cpu.threading.SmartThreads.state());
				}
				land[kind][round] = got;
				around[kind][round] = (double) chunks / n;
				say("%s: land %.1f s, flight %.0f chunks; %s", names[kind], got, around[kind][round], mid);
			}
			for (int k = 0; k < 5; k++) say("mean %s: land %.2f %s, flight %.1f", names[k], java.util.Arrays.stream(land[k]).average().orElse(0), java.util.Arrays.toString(land[k]), java.util.Arrays.stream(around[k]).average().orElse(0));
			c.runOnClient(client -> client.options.framerateLimit().set(260));
			set(n -> n.smartThreads = true);
			c.waitTicks(200);
			say("standing: %s", ask(client -> dev.nitrogenium.cpu.threading.SmartThreads.state()));
			c.runOnClient(client -> { client.options.hideGui = false; NitrogeniumConfig.get().advancedMenu = true; client.setScreen(new dev.nitrogenium.gui.NitrogeniumOptionsScreen(null)); });
			c.runOnClient(client -> { try { var m = dev.nitrogenium.gui.NitrogeniumOptionsScreen.class.getDeclaredMethod("switchTab", dev.nitrogenium.gui.OptionPages.Tab.class); m.setAccessible(true); m.invoke(client.screen, dev.nitrogenium.gui.OptionPages.Tab.TERRAIN); } catch (Exception e) { say("tab %s", e); } });
			c.waitTicks(6);
			c.takeScreenshot("threads");
			c.runOnClient(client -> client.setScreen(null));
			say("faults '%s'", ask(client -> String.join(",", dev.nitrogenium.core.Faults.ids())));
		}
		say("end");
	}
}
