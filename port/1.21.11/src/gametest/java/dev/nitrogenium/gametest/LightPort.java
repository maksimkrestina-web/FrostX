package dev.nitrogenium.gametest;

import dev.nitrogenium.config.FarProfile;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.theme.Palette;
import java.util.Locale;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.*;
import net.minecraft.client.gui.screens.worldselection.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;

/** The interface of the game before and after. */
public class LightPort implements FabricClientGameTest {
	private ClientGameTestContext context;
	private int number;

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private void set(Consumer<NitrogeniumConfig> what) {
		context.runOnClient(c -> what.accept(NitrogeniumConfig.get()));
	}

	private void shot(String name) {
		context.waitTicks(6);
		say("%s: gl error %s, on %s", name, context.computeOnClient(c -> "" + org.lwjgl.opengl.GL11.glGetError()), dev.nitrogenium.gui.theme.Theme.on());
		context.takeScreenshot(String.format(Locale.ROOT, "%02d-%s", number++, name));
	}

	private void screen(String name, Consumer<Minecraft> open) {
		context.runOnClient(open::accept);
		shot(name);
	}

	private void close() {
		context.runOnClient(c -> c.setScreen(null));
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
			n.advancedMenu = true;
			n.farDistance = 0;
			client.getLanguageManager().setSelected("ru_ru");
			client.options.languageCode = "ru_ru";
			client.reloadResourcePacks();
		});
		c.waitTicks(20);
		c.waitFor(client -> client.getOverlay() == null, 2400);
		c.getInput().resizeWindow(1280, 720);
		c.waitTicks(20);
		shot("title-before");
		set(n -> n.theme = true);
		c.waitTicks(10);
		shot("title");
		screen("options", client -> client.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(new TitleScreen(), client.options)));
		screen("video", client -> client.setScreen(new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(new TitleScreen(), client.options)));
		try (TestSingleplayerContext world = c.worldBuilder().setUseConsistentSettings(false).adjustSettings(s -> {
			s.setSeed("nitro-light-7");
			s.setGameMode(WorldCreationUiState.SelectedGameMode.SURVIVAL);
			s.setAllowCommands(true);
		}).create()) {
			TestServerContext server = world.getServer();
			for (String g : new String[]{"send_command_feedback false", "spawn_mobs false", "advance_time false", "advance_weather false"}) server.runCommand("gamerule " + g);
			for (String s : new String[]{"time set 3500", "weather clear", "tp @a 150 92 210 -90 18", "gamemode survival @a", "effect give @a resistance infinite 4 true", "effect give @a slow_falling infinite 0 true",
					"give @a diamond_pickaxe[enchantments={efficiency:5,unbreaking:3},damage=500]", "give @a iron_sword", "give @a bow", "give @a cobblestone 192", "give @a oak_log 40", "give @a bread 12", "give @a torch 64", "give @a white_wool 3",
					"give @a enchanted_golden_apple 2", "item replace entity @a armor.chest with diamond_chestplate", "item replace entity @a armor.head with iron_helmet", "item replace entity @a weapon.offhand with shield", "xp add @a 17 levels", "xp add @a 20 points", "damage @p 7", "effect give @a speed 90 1", "effect give @a hunger 5 3"}) server.runCommand(s);
			c.waitTicks(60);
			set(n -> n.theme = false);
			c.waitTicks(8);
			screen("inventory-before", client -> client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
			set(n -> n.theme = true);
			c.waitTicks(8);
			c.getInput().setCursorPos(470, 440);
			shot("inventory");
			close();
			server.runCommand("tellraw @a [{\"text\":\"<Steve> \",\"color\":\"white\"},{\"text\":\"Привет! Кто идёт в крепость?\"}]");
			server.runCommand("tellraw @a [{\"text\":\"<Alex> \",\"color\":\"white\"},{\"text\":\"Я иду, только возьму факелы и немного еды в дорогу, а то в прошлый раз не хватило\"}]");
			server.runCommand("tellraw @a {\"text\":\"Alex получил достижение [Каменный век]\",\"color\":\"green\"}");
			server.runCommand("bossbar add a {\"text\":\"Дракон Края\"}");
			server.runCommand("bossbar set a players @a");
			server.runCommand("bossbar set a color purple");
			server.runCommand("bossbar set a value 60");
			server.runCommand("scoreboard objectives add s dummy {\"text\":\"Очки\"}");
			server.runCommand("scoreboard players set Steve s 5");
			server.runCommand("scoreboard players set Alex s 12");
			server.runCommand("scoreboard objectives setdisplay sidebar s");
			server.runCommand("recipe give @a minecraft:torch");
			c.waitTicks(20);
			shot("hud");
			screen("chat", client -> client.setScreen(new ChatScreen("/gamemode ", false)));
			close();
			screen("pause", client -> client.setScreen(new PauseScreen(true)));
			screen("style-page", client -> {
				client.setScreen(new dev.nitrogenium.gui.NitrogeniumOptionsScreen(null));
				try {
					var m = dev.nitrogenium.gui.NitrogeniumOptionsScreen.class.getDeclaredMethod("switchTab", dev.nitrogenium.gui.OptionPages.Tab.class);
					m.setAccessible(true);
					m.invoke(client.screen, dev.nitrogenium.gui.OptionPages.Tab.THEME);
				} catch (Exception e) {
					say("tab %s", e);
				}
			});
			close();
			c.getInput().setCursorPos(20, 20);
			Object[][] all = {{"chest", MenuType.GENERIC_9x6}, {"crafting", MenuType.CRAFTING}, {"furnace", MenuType.FURNACE}, {"anvil", MenuType.ANVIL}, {"enchanting", MenuType.ENCHANTMENT}, {"brewing", MenuType.BREWING_STAND},
					{"beacon", MenuType.BEACON}, {"stonecutter", MenuType.STONECUTTER}, {"trade", MenuType.MERCHANT}, {"smithing", MenuType.SMITHING}};
			for (Object[] o : all) screen((String) o[0], client -> MenuScreens.create((MenuType<?>) o[1], client, 0, Component.literal(o[0].equals("chest") ? "Большой сундук" : (String) o[0])));
			close();
			server.runCommand("gamemode creative @a");
			c.waitTicks(10);
			screen("creative", client -> client.setScreen(new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(client.player, client.player.connection.enabledFeatures(), true)));
			close();
			screen("advancements", client -> client.setScreen(new net.minecraft.client.gui.screens.advancements.AdvancementsScreen(client.player.connection.getAdvancements())));
			close();
			set(n -> n.themePalette = Palette.VIOLET);
			c.waitTicks(12);
			screen("inventory-violet", client -> client.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(client.player)));
			close();
			set(n -> { n.themePalette = Palette.EMERALD; n.themeClear = 0.4; });
			c.waitTicks(12);
			screen("chest-emerald", client -> MenuScreens.create(MenuType.GENERIC_9x6, client, 0, Component.literal("Сундук")));
			close();
			set(n -> n.theme = false);
			c.waitTicks(10);
			screen("chest-off", client -> MenuScreens.create(MenuType.GENERIC_9x6, client, 0, Component.literal("Сундук")));
			close();
			set(n -> { n.theme = true; n.themePalette = Palette.ICE; n.themeClear = 0.1; });
			c.waitTicks(10);
		}
		c.waitTicks(20);
		screen("worlds", client -> client.setScreen(new SelectWorldScreen(new TitleScreen())));
		c.waitTicks(20);
		shot("worlds");
		say("end");
	}
}
