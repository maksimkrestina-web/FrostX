package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Takes the best tool of the hotbar when one begins to dig: the right one before the fast one, Fortune for ore, Silk Touch for glass
 * and ice. When the digging is over the hand gets back what it held. Only the chosen slot changes, as with the keys 1 to 9.
 */
public final class AutoTool {
	private static final int PAUSE = 10;
	private static final float[] SPEED = new float[9];
	private static final boolean[] CORRECT = new boolean[9], USABLE = new boolean[9];
	private static final int[] GAIN = new int[9];
	private static int before = -1, chosen = -1, idle;

	private AutoTool() {
	}

	/** A block is about to be dug; true if another slot has been taken. */
	public static boolean onStartDigging(Minecraft client, BlockPos pos) {
		idle = 0;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.autoTool || client.player == null || client.level == null || client.player.getAbilities().instabuild) return false;
		BlockState state = client.level.getBlockState(pos);
		if (state.isAir() || state.getDestroySpeed(client.level, pos) <= 0f) return false; // falls at once, or never
		Inventory inv = client.player.getInventory();
		String block = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		boolean ore = block.endsWith("_ore") || block.equals("glowstone") || block.equals("ancient_debris");
		boolean whole = block.contains("glass") || block.contains("ice") && !block.contains("dice") || block.equals("sea_lantern") || block.equals("ender_chest") || block.endsWith("bookshelf") || block.contains("coral");
		for (int i = 0; i < 9; i++) {
			ItemStack s = inv.getItem(i);
			SPEED[i] = s.isEmpty() ? 1f : speed(s, state);
			CORRECT[i] = !s.isEmpty() && s.isCorrectToolForDrops(state);
			USABLE[i] = !(cfg.toolGuard && ToolGuard.nearlyBroken(s));
			GAIN[i] = s.isEmpty() || !ore && !whole ? 0 : ore ? level(s, Enchantments.FORTUNE) : Math.min(1, level(s, Enchantments.SILK_TOUCH));
		}
		int now = Ui.selected(inv), best = ToolPicker.pick(SPEED, CORRECT, USABLE, GAIN, now, state.requiresCorrectToolForDrops());
		if (best == now) return false;
		if (before < 0 || chosen != now) before = now;
		Ui.select(inv, chosen = best);
		return true;
	}

	private static int level(ItemStack s, ResourceKey<Enchantment> which) {
		for (var e : s.getEnchantments().entrySet()) {
			Holder<Enchantment> h = e.getKey();
			if (h.is(which)) return e.getIntValue();
		}
		return 0;
	}

	/** Efficiency adds the square of its level and one, as in the game. */
	private static float speed(ItemStack s, BlockState state) {
		float v = s.getDestroySpeed(state);
		int e = v > 1f ? level(s, Enchantments.EFFICIENCY) : 0;
		return e > 0 ? v + e * e + 1 : v;
	}

	public static void onTick(Minecraft client) {
		if (before < 0) return;
		if (client.player == null || client.gameMode == null) {
			reset();
			return;
		}
		Inventory inv = client.player.getInventory();
		// the player has taken something else: nothing to give back
		if (Ui.selected(inv) != chosen || !NitrogeniumConfig.get().autoToolReturn) reset();
		else if (client.gameMode.isDestroying() || client.options.keyAttack.isDown()) idle = 0;
		else if (++idle >= PAUSE) {
			Ui.select(inv, before);
			reset();
		}
	}

	public static void reset() {
		before = chosen = -1;
		idle = 0;
	}
}
