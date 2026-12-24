package dev.nitrogenium.gametest;

import java.util.Arrays;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** The same places and the same ways of the camera for every build that is compared. Prints one line per scene. */
public class Bench implements FabricClientGameTest {
	private ClientGameTestContext context;
	private static final int DISTANCE = Integer.getInteger("bench.distance", 12);

	// ---- clocks, fed by a mixin: a frame without the game tick (and without the test harness, which waits there), and the tick
	private static final long[] TIMES = new long[1 << 20], TICKS = new long[1 << 14];
	private static volatile boolean recording;
	private static int count, tickCount;
	private static long begun, tickBegun;

	public static void begin() {
		begun = System.nanoTime();
	}

	public static void end() {
		if (recording && begun != 0 && count < TIMES.length) TIMES[count++] = System.nanoTime() - begun;
		begun = 0;
	}

	public static void tickBegin() {
		tickBegun = System.nanoTime();
	}

	public static void tickEnd() {
		if (recording && tickBegun != 0 && tickCount < TICKS.length) TICKS[tickCount++] = System.nanoTime() - tickBegun;
		tickBegun = 0;
	}

	private void ticks(int n) {
		context.waitTicks(n);
	}

	private void scene(String name, int ticks) {
		long from = System.currentTimeMillis();
		context.runOnClient(c -> {
			count = tickCount = 0;
			recording = true;
		});
		ticks(ticks);
		context.runOnClient(c -> recording = false);
		long to = System.currentTimeMillis();
		int n = count;
		long[] all = Arrays.copyOf(TIMES, n);
		Arrays.sort(all);
		double tickSum = 0;
		for (int i = 0; i < tickCount; i++) tickSum += TICKS[i];
		// the middle 90 %: what one picture costs
		double mean = 0;
		int a = n / 20, b = n - n / 20;
		for (int i = a; i < b; i++) mean += all[i];
		mean /= Math.max(1, b - a);
		double low = 0;
		int k = Math.max(1, n / 100);
		for (int i = n - k; i < n; i++) low += all[i];
		System.out.printf(java.util.Locale.ROOT, "[Bench] %-10s frame %.3f ms (%.0f fps) median %.3f p95 %.3f | tick %.2f ms | worst 1%% %.2f ms | frames %d | from %d to %d%n", name, mean / 1e6, 1e9 / mean,
				n == 0 ? 0 : all[n / 2] / 1e6, n == 0 ? 0 : all[(int) (n * 0.95)] / 1e6, tickCount == 0 ? 0 : tickSum / tickCount / 1e6, low / k / 1e6, n, from, to);
	}

	private void run(TestServerContext server, String... commands) {
		for (String c : commands) server.runCommand(c);
	}

	/** Until every chunk around has arrived and is drawn. */
	private void settle(TestServerContext server, int chunks) {
		int last = -1, same = 0;
		for (int i = 0; i < 400 && same < 6; i++) {
			server.runOnServer(s -> {
				for (var player : s.getPlayerList().getPlayers()) {
					try {
						for (String f : new String[]{"desiredChunksPerTick", "batchQuota"}) {
							var field = player.connection.chunkSender.getClass().getDeclaredField(f);
							field.setAccessible(true);
							field.setFloat(player.connection.chunkSender, 64f);
						}
					} catch (ReflectiveOperationException e) {
						throw new AssertionError(e);
					}
				}
			});
			ticks(5);
			int n = context.computeOnClient(c -> c.level.getChunkSource().getLoadedChunksCount());
			boolean drawn = context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections());
			same = n == last && n >= chunks && drawn ? same + 1 : 0;
			last = n;
		}
		System.out.println("[Bench] settled with " + last + " chunks");
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(DISTANCE);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.framerateLimit().set(260);
			client.options.menuBackgroundBlurriness().set(0);
			client.options.pauseOnLostFocus = false;
			client.options.hideGui = false;
			client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false)
				.adjustSettings(s -> {
					s.setSeed("nitro-light-7");
					s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
					s.setGenerateStructures(false);
				}).create()) {
			TestServerContext server = world.getServer();
			run(server, "gamerule sendCommandFeedback false", "gamerule send_command_feedback false", "gamerule doMobSpawning false", "gamerule spawn_mobs false", "gamerule doDaylightCycle false",
					"gamerule advance_time false", "gamerule doWeatherCycle false", "gamerule advance_weather false", "gamerule randomTickSpeed 0", "gamerule random_tick_speed 0",
					"time set 6000", "weather clear", "gamemode spectator @a", "tp @a 110 124 100 200 16");
			ticks(40);
			settle(server, (2 * DISTANCE - 1) * (2 * DISTANCE - 1));
			run(server, "kill @e[type=!player]", "gamemode creative @a", "tp @a 110 124 100 200 16");
			c.runOnClient(client -> client.player.getAbilities().flying = true);
			ticks(100);
			c.takeScreenshot("b-still");
			scene("still", 120);
			// what a player sees who plays: hearts, food, armour, experience, things in the bar and in the hand, effects
			run(server, "setblock 110 123 100 stone", "tp @a 110.5 124 100.5 200 16", "gamemode survival @a", "effect give @a speed 1000", "effect give @a night_vision 1000", "xp add @a 37 levels", "damage @p 5",
					"item replace entity @a armor.chest with diamond_chestplate", "item replace entity @a armor.head with iron_helmet", "item replace entity @a weapon.offhand with torch 32");
			String[] things = {"diamond_sword", "bow", "cobblestone 64", "oak_log 17", "bread 12", "iron_pickaxe[damage=100]", "water_bucket", "chest 3", "glass_pane 40"};
			for (int i = 0; i < 9; i++) run(server, "item replace entity @a hotbar." + i + " with " + things[i]);
			ticks(60);
			c.takeScreenshot("b-hud");
			scene("hud", 120);
			run(server, "gamemode creative @a", "clear @a", "effect clear @a", "setblock 110 123 100 air", "tp @a 110 124 100 200 16");
			c.runOnClient(client -> client.player.getAbilities().flying = true);
			ticks(60);
			// looking around, one turn in ten seconds
			c.runOnClient(client -> turning = true);
			scene("turn", 200);
			c.runOnClient(client -> turning = false);
			// down at the ground from above
			run(server, "tp @a 110 170 100 30 60");
			ticks(60);
			scene("down", 100);
			// mobs and blocks with models of their own
			run(server, "tp @a 110 124 100 200 16", "fill 96 119 60 126 119 92 stone", "fill 96 120 60 126 130 92 air");
			for (int i = 0; i < 120; i++) {
				String[] kinds = {"zombie", "cow", "sheep", "creeper", "villager", "skeleton", "pig", "chicken"};
				run(server, "summon " + kinds[i % 8] + " " + (97 + i % 15 * 2) + " 120 " + (62 + i / 15 * 3) + " {NoAI:1b,Silent:1b,PersistenceRequired:1b}");
			}
			run(server, "tp @a 111 126 100 180 24");
			ticks(100);
			c.takeScreenshot("b-mobs");
			scene("mobs", 120);
			run(server, "kill @e[type=!player]");
			for (int z = 62; z < 92; z += 3) run(server, "fill 97 120 " + z + " 125 120 " + z + (z % 2 == 0 ? " chest" : " oak_sign"));
			ticks(100);
			c.takeScreenshot("b-chests");
			scene("chests", 120);
			run(server, "fill 96 120 60 126 130 92 air", "tp @a 110 135 100 200 20");
			ticks(40);
			// flying: new chunks arrive, are built and uploaded
			c.runOnClient(client -> {
				client.player.getAbilities().flying = true;
				client.player.getAbilities().setFlyingSpeed(0.12f);
				client.options.keyUp.setDown(true);
				client.options.keySprint.setDown(true);
			});
			scene("fly", 300);
			c.runOnClient(client -> {
				client.options.keyUp.setDown(false);
				client.options.keySprint.setDown(false);
			});
			System.out.println("[Bench] flew to " + c.computeOnClient(client -> client.player.blockPosition().toShortString()));
			ticks(60);
			// everything is built anew
			settle(server, (2 * DISTANCE - 1) * (2 * DISTANCE - 1));
			long t = System.nanoTime();
			c.runOnClient(client -> client.levelRenderer.allChanged());
			c.runOnClient(client -> {
				count = tickCount = 0;
				recording = true;
			});
			for (int i = 0, same = 0; i < 2000 && same < 3; i++) {
				ticks(1);
				same = i > 4 && c.computeOnClient(client -> client.levelRenderer.hasRenderedAllSections()) ? same + 1 : 0;
			}
			c.runOnClient(client -> recording = false);
			System.out.printf(java.util.Locale.ROOT, "[Bench] rebuild   %.0f ms%n", (System.nanoTime() - t) / 1e6 - 150);
			c.takeScreenshot("b-end");
		}
		System.out.println("[Bench] end");
	}

	public static volatile boolean turning;
}
