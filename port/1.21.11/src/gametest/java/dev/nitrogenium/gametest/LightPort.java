package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.cpu.threading.SmartThreads;
import dev.nitrogenium.cpu.threading.ThreadBudget;
import java.util.Arrays;
import java.util.Locale;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** The game as it is played, no harness: how fast does land appear with so many threads. */
public class LightPort implements ClientModInitializer {
	private static final String[] NAMES = {"pool 1", "pool 2", "pool 3", "smart", "before"};
	private static final int ROUNDS = 0, AROUND = 330;
	private int phase, run = -1, wait, n;
	private long began;
	private double land;
	private double chunks;
	private String mid = "";
	private final double[][] lands = new double[5][ROUNDS], flights = new double[5][ROUNDS], lates = new double[5][ROUNDS];
	private long lastFrame;
	private int late, frames;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	/** Share of the chunks within 10 around a place that are there, in percent. */
	private static double there(Minecraft c, double x, double z) {
		int cx = (int) Math.floor(x) >> 4, cz = (int) Math.floor(z) >> 4, all = 0, have = 0;
		for (int j = -10; j <= 10; j++) for (int i = -10; i <= 10; i++) {
			if (i * i + j * j > 100) continue;
			all++;
			if (c.level.getChunkSource().hasChunk(cx + i, cz + j)) have++;
		}
		return 100.0 * have / all;
	}

	private static void command(Minecraft c, String s) {
		var server = c.getSingleplayerServer();
		server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), s));
	}

	@Override
	public void onInitializeClient() {
		ClientTickEvents.END_CLIENT_TICK.register(c -> {
			try {
				tick(c);
			} catch (Throwable t) {
				t.printStackTrace();
				say("FAILED %s", t);
				say("end");
				Runtime.getRuntime().halt(1);
			}
		});
	}

	private int kind() {
		int round = run / 5, q = (run % 5 + round * 2) % 5;
		return round % 2 == 0 ? q : 4 - q;
	}

	private void tick(Minecraft c) throws Exception {
		if (phase == 0 && c.getOverlay() == null && c.screen != null && c.level == null) {
			phase = 1;
			c.options.renderDistance().set(10);
			c.options.simulationDistance().set(5);
			c.options.enableVsync().set(false);
			c.options.framerateLimit().set(30);
			c.options.pauseOnLostFocus = false;
			c.options.hideGui = true;
			c.getWindow().setWindowed(320, 240);
			NitrogeniumConfig n = NitrogeniumConfig.get();
			n.governorEnabled = false;
			n.farDistance = 0;
			n.rememberWorld = false;
			n.easterEggs = false;
			var f = ThreadBudget.class.getDeclaredField("forced");
			f.setAccessible(true);
			f.setInt(null, 2);
			c.createWorldOpenFlows().createFreshLevel("free", new LevelSettings("free", GameType.SPECTATOR, false, Difficulty.PEACEFUL, true, new GameRules(WorldDataConfiguration.DEFAULT.enabledFeatures()), WorldDataConfiguration.DEFAULT),
					new WorldOptions(4242L, true, false), WorldPresets::createNormalWorldDimensions, new TitleScreen());
			return;
		}
		if (c.level == null || c.player == null || c.getSingleplayerServer() == null) return;
		if (c.screen != null) c.setScreen(null);
		if (phase == 1) {
			if (++wait < 200) return;
			say("cores %d; %s", Runtime.getRuntime().availableProcessors(), SmartThreads.state());
			phase = 2;
		}
		double at = (System.nanoTime() - began) / 1e9;
		if (phase == 2) { // the next place
			if (++run >= ROUNDS * 5) {
				for (int k = 0; k < 5; k++) say("mean %s: land %.2f s %s, flight %.1f %% there %s", NAMES[k], Arrays.stream(lands[k]).average().orElse(0), text(lands[k]), Arrays.stream(flights[k]).average().orElse(0), text(flights[k]));
				say("end");
				System.out.flush();
				phase = 9;
				Runtime.getRuntime().halt(0);
			}
			int k = kind();
			NitrogeniumConfig.get().smartThreads = k == 3;
			phase = 3;
			wait = 0;
			return;
		}
		if (phase == 3 && ++wait >= 20) {
			int k = kind();
			if (k != 3) {
				var m = SmartThreads.class.getDeclaredMethod("hand", int.class, int.class);
				m.setAccessible(true);
				m.invoke(null, k == 4 ? 2 : k + 1, 2);
			}
			command(c, "execute as @a in overworld run tp @s " + (20000 + run * 3000) + " 140 -8000 -90 25");
			began = System.nanoTime();
			phase = 4;
			return;
		}
		double have = there(c, 20000 + run * 3000 + (phase == 5 ? at * 45 : 0), -8000);
		if (phase == 4 && have >= 97 || phase == 4 && at > 60) {
			land = at;
			began = System.nanoTime();
			chunks = n = 0;
			mid = "";
			phase = 5;
			return;
		}
		if (phase == 5) {
			command(c, "tp @a " + String.format(Locale.ROOT, "%.2f", 20000 + run * 3000 + at * 45) + " 140 -8000 -90 25");
			if (at > 4) {
				chunks += have;
				n++;
				if (at > 6 && mid.isEmpty()) mid = SmartThreads.state();
			}
			if (at > 12) {
				int k = kind(), r = run / 5;
				lands[k][r] = land;
				flights[k][r] = chunks / n;
				say("%s: land %.1f s, flight %.0f %% there; %s", NAMES[k], land, flights[k][r], mid);
				phase = 2;
			}
		}
	}

	private static String text(double[] a) {
		StringBuilder b = new StringBuilder("(");
		for (double d : a) b.append(b.length() > 1 ? " " : "").append(String.format(Locale.ROOT, "%.1f", d));
		return b + ")";
	}
}
