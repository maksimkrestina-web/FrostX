package dev.nitrogenium.gametest;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.theme.Palette;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.map.Waypoints;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.client.gui.screens.worldselection.*;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Every utility once, in the game. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private TestServerContext server;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private void set(Consumer<NitrogeniumConfig> what) {
		context.runOnClient(c -> what.accept(NitrogeniumConfig.get()));
	}

	private void shot(String name) {
		say("%s: gl error %s", name, context.computeOnClient(c -> "" + org.lwjgl.opengl.GL11.glGetError()));
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	private void open(String name, Consumer<Minecraft> what) {
		context.runOnClient(what::accept);
		context.waitTicks(8);
		shot(name);
	}

	private void close() {
		context.runOnClient(c -> c.setScreen(null));
		context.waitTicks(3);
	}

	private void run(String... commands) {
		for (String s : commands) server.runCommand(s);
	}

	private void click(double x, double y) {
		context.getInput().setCursorPos(x, y);
		context.waitTicks(1);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		context = c;
		c.runOnClient(client -> {
			client.options.renderDistance().set(6);
			client.options.simulationDistance().set(5);
			client.options.enableVsync().set(false);
			client.options.pauseOnLostFocus = false;
			client.options.guiScale().set(2);
			NitrogeniumConfig n = NitrogeniumConfig.get();
			n.governorEnabled = false;
			n.minimap = false;
			n.farDistance = 0;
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
			s.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
			s.setAllowCommands(true);
		}).create()) {
			server = world.getServer();
			for (String g : new String[]{"send_command_feedback false", "spawn_mobs false", "advance_time false", "advance_weather false"}) server.runCommand("gamerule " + g);
			run("time set 3500", "weather clear", "tp @a 150 92 210 -90 18", "gamemode survival @a", "effect give @a resistance infinite 4 true", "effect give @a slow_falling infinite 0 true",
					"give @a diamond_pickaxe[enchantments={efficiency:5,unbreaking:3},damage=500]", "give @a iron_sword", "give @a bow", "give @a cobblestone 192", "give @a oak_log 40", "give @a bread 12", "give @a torch 64", "give @a white_wool 3",
					"give @a shulker_box[container=[{slot:0,item:{id:torch,count:64}},{slot:1,item:{id:emerald,count:12}},{slot:9,item:{id:diamond,count:5}}]]", "give @a arrow 22",
					"item replace entity @a armor.chest with diamond_chestplate[damage=100]", "item replace entity @a armor.head with iron_helmet[damage=150]", "item replace entity @a weapon.offhand with shield", "xp add @a 17 levels", "effect give @a speed 90 1", "effect give @a poison 40 0", "effect give @a night_vision infinite 0");
			c.waitTicks(60);
			run("fill 152 90 206 160 90 214 stone", "fill 152 91 206 160 95 214 air", "setblock 156 91 210 chest", "setblock 157 91 213 wheat[age=4]", "tp @a 153.5 91 210.5 -90 28");
			for (int i = 0; i < 20; i++) run("item replace block 156 91 210 container." + (i * 5 % 27) + " with " + new String[]{"torch 12", "emerald 3", "oak_log 9", "bread 4", "torch 20", "iron_ingot 7"}[i % 6]);
			run("summon horse 155.5 91 212.5 {NoAI:1b,Tame:1b,CustomName:\"Гром\"}");
			set(n -> {
				n.infoHud = n.telemetryHud = n.lookAtHud = n.durabilityHud = n.compassBar = n.keysHud = n.minimap = n.effectsHud = true;
				n.infoHudSpeed = n.infoHudNether = n.infoHudBiome = n.infoHudLight = n.infoHudFps = n.infoHudTime = n.infoHudClock = true;
				n.hudShowChunkLine = true;
			});
			c.runOnClient(client -> {
				Waypoints.addAt(client, "Дом", 190, 95, 205);
				Waypoints.addAt(client, "Крепость", 420, 70, 260);
				Waypoints.Waypoint p = Waypoints.addAt(client, "Шахта", 150, 40, 400);
				Waypoints.aim(p);
			});
			c.waitTicks(40);
			c.runOnClient(client -> client.getToastManager().clear());
			run("kill @e[type=horse]", "effect clear @a poison", "give @a emerald 7", "summon item 153.5 91.5 210.5 {Item:{id:\"minecraft:gold_ingot\",count:5}}");
			c.getInput().pressKey(client -> client.keyScreenshot);
			for (int i = 0; i < 80 && c.computeOnClient(client -> dev.nitrogenium.util.shots.Shots.taken()) < 1; i++) c.waitTicks(1);
			c.waitTicks(16);
			c.runOnClient(client -> client.getToastManager().clear());
			c.waitTicks(4);
			shot("panels");
			set(n -> { n.infoHudTemperature = true; n.hudShowDiagnostics = false; n.hudShowChunkLine = false; });
			c.getInput().resizeWindow(1200, 540);
			c.waitTicks(10);
			shot("panels-phone");
			set(n -> { n.minimap = false; });
			c.waitTicks(10);
			shot("panels-phone-no-map");
			set(n -> { n.minimap = true; });
			c.getInput().resizeWindow(1280, 720);
			c.waitTicks(10);
			c.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
			c.waitTicks(10);
			int[] at = c.computeOnClient(client -> {
				for (var b : net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(client.screen)) if (b instanceof dev.nitrogenium.gui.cryo.CryoButton && b.getMessage().getString().startsWith("Поиск")) return new int[]{b.getX() * 2 + 10, b.getY() * 2 + 10};
				return new int[]{0, 0};
			});
			click(at[0], at[1]);
			c.getInput().typeChars("факел");
			c.waitTicks(8);
			c.getInput().setCursorPos(640, 560);
			c.waitTicks(4);
			shot("chest-search");
			c.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
			c.waitTicks(3);
			c.getInput().setCursorPos(at[0] - 60, at[1]);
			c.waitTicks(20);
			shot("chest-button-tip");
			close();
			open("inventory", client -> client.setScreen(new InventoryScreen(client.player)));
			int[] lock = c.computeOnClient(client -> {
				for (var b : net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(client.screen)) if (b instanceof dev.nitrogenium.gui.cryo.CryoButton && b.getMessage().getString().startsWith("Запереть")) return new int[]{b.getX() * 2 + 10, b.getY() * 2 + 10};
				return new int[]{0, 0};
			});
			click(lock[0], lock[1]);
			click(498, 380);
			click(534, 380);
			c.waitTicks(2);
			shot("locks");
			click(lock[0], lock[1]);
			for (int[] p : new int[][]{{498, 494}, {750, 494}, {534, 380}}) {
				c.getInput().setCursorPos(p[0], p[1]);
				c.waitTicks(5);
				shot("tooltip");
			}
			close();
			open("editor", client -> client.setScreen(new dev.nitrogenium.gui.hud.HudEditorScreen(null)));
			close();
			run("time set 18000", "fill 150 90 200 175 90 225 stone", "fill 150 91 200 175 97 225 air", "fill 162 98 200 175 98 225 stone", "setblock 158 91 206 torch", "tp @a 154.5 92 212.5 -90 25");
			set(n -> { n.lightOverlay = n.chunkBorders = true; n.infoHud = n.telemetryHud = n.lookAtHud = n.durabilityHud = n.compassBar = n.keysHud = n.minimap = false; });
			c.waitTicks(50);
			shot("light-overlay");
			set(n -> { n.shaders.enabled = true; });
			c.waitTicks(60);
			shot("light-overlay-shaders");
			set(n -> { n.shaders.enabled = n.lightOverlay = n.chunkBorders = false; });
			c.waitTicks(20);
			run("effect clear @a", "effect give @a slow_falling infinite 0 true", "damage @p 16 generic");
			c.waitTicks(10);
			shot("danger");
		}
		c.waitTicks(10);
		c.runOnClient(client -> client.setScreen(new TitleScreen()));
		c.waitTicks(10);
		say("end");
	}
}
