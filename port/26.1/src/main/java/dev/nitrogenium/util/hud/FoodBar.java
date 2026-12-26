package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.food.FoodProperties;

/**
 * What the game does not say about food, drawn on its own hunger bar: a golden line for the saturation that is used up first, and
 * with food in the hand what it would add, softly blinking.
 */
public final class FoodBar {
	private static final Identifier FULL = Identifier.withDefaultNamespace("hud/food_full"), HALF = Identifier.withDefaultNamespace("hud/food_half");
	private static final int WIDTH = 81, GOLD = 0xFFFFC94D;

	private FoodBar() {
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (!NitrogeniumConfig.get().foodInfo || client.gameMode == null || !client.gameMode.canHurtPlayer()) return;
		// the hearts of a horse stand where the food would be
		if (client.player.getVehicle() instanceof LivingEntity v && v.showVehicleHealth()) return;
		int right = c.guiWidth() / 2 + 91, y = c.guiHeight() - 39;
		FoodData food = client.player.getFoodData();
		int level = food.getFoodLevel();
		float rest = food.getSaturationLevel();
		line(c, right, y, 0f, rest, GOLD);
		FoodProperties held = client.player.getMainHandItem().get(DataComponents.FOOD);
		if (held == null) held = client.player.getOffhandItem().get(DataComponents.FOOD);
		if (held == null || level >= 20 && !held.canAlwaysEat()) return;
		float blink = 0.55f + 0.35f * (float) Math.sin(System.nanoTime() / 1e9 * 4.2);
		int then = Math.min(20, level + held.nutrition()), color = Math.round(blink * 255) << 24 | 0xffffff;
		for (int i = level / 2; i < 10 && i * 2 < then; i++) Ui.sprite(c, i * 2 + 1 < then ? FULL : HALF, right - i * 8 - 9, y, 9, 9, color);
		float after = Math.min(then, rest + held.saturation());
		if (after > rest) line(c, right, y, rest, after, Math.round(blink * 220) << 24 | GOLD & 0xffffff);
	}

	private static void line(GuiGraphicsExtractor c, int right, int y, float from, float to, int color) {
		int a = right - Math.round(from / 20f * WIDTH), b = right - Math.round(Math.min(20f, to) / 20f * WIDTH);
		if (a > b) c.fill(b, y + 9, a, y + 10, color);
	}
}
