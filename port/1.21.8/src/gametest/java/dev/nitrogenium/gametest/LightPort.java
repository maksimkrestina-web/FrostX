package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.entity.Groups;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;

/** Creatures drawn together against creatures drawn one by one. */
public class LightPort implements FabricClientGameTest {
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

	private static double[] diff(Path a, Path b) {
		try {
			BufferedImage x = ImageIO.read(a.toFile()), y = ImageIO.read(b.toFile());
			long sum = 0, big = 0, n = (long) x.getWidth() * x.getHeight();
			for (int j = 0; j < x.getHeight(); j++) for (int i = 0; i < x.getWidth(); i++) {
				int p = x.getRGB(i, j), q = y.getRGB(i, j), d = 0;
				for (int s = 0; s < 24; s += 8) d = Math.max(d, Math.abs((p >> s & 255) - (q >> s & 255)));
				sum += d;
				if (d > 8) big++;
			}
			return new double[]{100.0 * big / n, (double) sum / n};
		} catch (java.io.IOException e) {
			throw new AssertionError(e);
		}
	}

	private Path shot(String name, boolean together) {
		context.runOnClient(c -> NitrogeniumConfig.get().entityCulling = together);
		context.waitTicks(3);
		return context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	private void place(TestServerContext server, String name, String tp) {
		server.runCommand(tp);
		context.waitTicks(20);
		settle();
		Path a = shot(name + "-together", true);
		int drawn = context.computeOnClient(c -> Groups.drawn());
		Path b = shot(name + "-one-by-one", false), c = shot(name + "-again", true);
		double[] d = diff(a, b), noise = diff(a, c);
		say("%s: %d buffers, together against one by one %.4f%% (mean %.4f), the same twice %.4f%% (mean %.4f), gl error %d", name, drawn, d[0], d[1], noise[0], noise[1],
				context.computeOnClient(k -> org.lwjgl.opengl.GL11.glGetError()));
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(5);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.hideGui = false;
			client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			client.options.bobView().set(false);
			NitrogeniumConfig.get().governorEnabled = false;
			NitrogeniumConfig.get().animateOnlyVisible = false;
		});
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			s.setGenerateStructures(false);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"sendCommandFeedback false", "doMobSpawning false", "doDaylightCycle false", "doWeatherCycle false", "mobGriefing false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 6000", "weather clear", "gamemode spectator @a", "tp @a 116 126 96 180 25"}) server.runCommand(s);
			c.waitTicks(60);
			settle();
			for (String s : new String[]{"fill 96 119 60 136 135 98 air", "fill 96 119 60 136 119 98 smooth_stone"}) server.runCommand(s);
			c.waitTicks(20);
			server.runCommand("kill @e[type=!player]");
			c.waitTicks(20);
			String n = "NoAI:1b,Silent:1b,PersistenceRequired:1b,Rotation:[20f,0f]";
			List<String> all = new ArrayList<>();
			String[] jobs = {"farmer", "librarian", "cleric", "armorer", "butcher", "none", "nitwit"}, lands = {"plains", "desert", "savanna", "taiga", "snow", "swamp", "jungle"};
			for (int i = 0; i < 12; i++) {
				all.add("villager;VillagerData:{profession:\"minecraft:" + jobs[i % 7] + "\",type:\"minecraft:" + lands[i * 3 % 7] + "\",level:" + (i % 5 + 1) + "}");
				all.add("zombie_villager;VillagerData:{profession:\"minecraft:" + jobs[i * 2 % 7] + "\",type:\"minecraft:" + lands[i * 5 % 7] + "\",level:" + (i % 5 + 1) + "}");
			}
			for (int i = 0; i < 10; i++) {
				all.add("horse;Variant:" + (i % 7 | (i * 3 % 5) << 8) + ",Tame:1b" + (i % 3 == 0 ? ",body_armor_item:{id:\"minecraft:diamond_horse_armor\",count:1},equipment:{body:{id:\"minecraft:diamond_horse_armor\",count:1}}" : ""));
				all.add("sheep;Color:" + i + "b");
				all.add("slime;Size:" + i % 3);
				all.add("pig;");
				all.add("spider;");
				all.add("cow;");
				all.add("drowned;");
				all.add(i % 2 == 0 ? "creeper;powered:1b" : "enderman;");
				all.add("zombie;ArmorItems:[{id:\"minecraft:iron_boots\",count:1},{id:\"minecraft:leather_leggings\",count:1},{id:\"minecraft:diamond_chestplate\",count:1},{id:\"minecraft:golden_helmet\",count:1}]"
						+ ",equipment:{feet:{id:\"minecraft:iron_boots\",count:1},legs:{id:\"minecraft:leather_leggings\",count:1},chest:{id:\"minecraft:diamond_chestplate\",count:1},head:{id:\"minecraft:golden_helmet\",count:1}}");
				all.add("skeleton;HandItems:[{id:\"minecraft:bow\",count:1},{}],equipment:{mainhand:{id:\"minecraft:bow\",count:1}}");
				all.add("wolf;Owner:[I;1,2,3,4],CollarColor:" + i + "b");
				all.add("cat;Owner:[I;1,2,3,4],CollarColor:" + (15 - i) + "b");
				all.add("chicken;CustomName:'\"Hen " + i + "\"',CustomNameVisible:1b");
			}
			for (String s : new String[]{"iron_golem;Health:20f", "snow_golem;", "allay;", "vex;", "witch;", "phantom;", "shulker;Color:3b", "shulker;Color:11b", "llama;Variant:1", "guardian;", "bee;", "fox;", "turtle;",
					"magma_cube;Size:1", "blaze;", "ghast;", "wither_skeleton;", "stray;", "glow_squid;", "axolotl;Variant:2", "warden;", "goat;", "camel;", "frog;", "piglin;", "strider;", "hoglin;", "wither;", "breeze;"}) all.add(s);
			int i = 0;
			for (String s : all) {
				int k = s.indexOf(';');
				String more = s.substring(k + 1);
				server.runCommand(String.format(Locale.ROOT, "summon %s %.1f 120 %.1f {%s%s}", s.substring(0, k), 98.5 + i % 18 * 2.1, 64.5 + i / 18 * 2.6, n, more.isEmpty() ? "" : "," + more));
				i++;
			}
			// things
			for (int k = 0; k < 8; k++) {
				server.runCommand("summon armor_stand " + (98.5 + k * 2) + " 120 92.5 {ShowArms:1b}");
				server.runCommand("summon oak_boat " + (99.5 + k * 4) + " 120 95 {Type:\"oak\"}");
				server.runCommand("summon boat " + (99.5 + k * 4) + " 120 95 {Type:\"oak\"}");
				server.runCommand("summon item " + (98.5 + k * 1.5) + " 120.2 90.5 {Item:{id:\"minecraft:" + new String[]{"diamond", "grass_block", "oak_log", "apple", "glass", "torch", "iron_sword", "chest"}[k] + "\",count:" + (k * 5 + 1) + "},NoGravity:1b,Age:-32768}");
				server.runCommand("summon end_crystal " + (118.5 + k * 2) + " 120 90.5 {ShowBottom:1b,BeamTarget:[I;116,124,80]}");
				server.runCommand("summon item_frame " + (100 + k) + " 120 88 {Facing:1b,Item:{id:\"minecraft:" + new String[]{"clock", "map", "stone", "stick", "bread", "bucket", "bow", "shield"}[k] + "\",count:1}}");
			}
			server.runCommand("setblock 110 120 88 oak_fence");
			for (int k = 0; k < 3; k++) server.runCommand("summon goat " + (111 + k) + " 120 " + (86 + k) + " {" + n + ",leash:[I;110,120,88]}");
			server.runCommand("setblock 118 120 63 chest");
			server.runCommand("setblock 119 120 63 stone");
			c.waitTicks(60);
			server.runCommand("tick freeze");
			c.waitTicks(10);
			int creatures = c.computeOnClient(client -> client.level.getEntityCount());
			say("creatures %d", creatures);
			place(server, "over", "tp @a 116.5 132 100 180 32");
			place(server, "front", "tp @a 107 122 74 160 8");
			place(server, "near", "tp @a 102.2 120.5 70 178 0");
			place(server, "back", "tp @a 125 123 62 20 12");
			place(server, "low", "tp @a 113 120.1 97 175 -2");
			server.runCommand("effect give @e[type=sheep] glowing 1000 0 true");
			server.runCommand("tick unfreeze");
			c.waitTicks(4);
			server.runCommand("tick freeze");
			c.waitTicks(10);
			place(server, "glowing", "tp @a 116.5 130 98 180 32");
			c.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
			server.runCommand("gamemode creative @a");
			place(server, "self", "tp @a 113 120 96 178 5");
		}
		say("end");
	}
}
