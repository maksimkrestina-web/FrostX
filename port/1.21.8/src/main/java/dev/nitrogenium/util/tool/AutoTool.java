package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Takes the best tool from the hotbar when a block is dug, and goes back to the slot held before
 * once digging has stopped. Only the selected slot changes, exactly like pressing 1-9; items are
 * never moved.
 */
public final class AutoTool {
	private static final int RETURN_TICKS = 10;
	private static final float[] SPEED = new float[9];
	private static final boolean[] CORRECT = new boolean[9], USABLE = new boolean[9];
	private static int before = -1, chosen = -1, idle;

	private AutoTool() {
	}

	/** Digging starts on a block: true when another slot was selected. */
	public static boolean onStartDigging(Minecraft client, BlockPos pos) {
		idle = 0;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.autoTool || client.player == null || client.level == null || client.player.getAbilities().instabuild) return false;
		BlockState state = client.level.getBlockState(pos);
		if (state.isAir() || state.getDestroySpeed(client.level, pos) <= 0f) return false; // breaks at once, or never
		Inventory inv = client.player.getInventory();
		for (int i = 0; i < 9; i++) {
			ItemStack s = inv.getItem(i);
			SPEED[i] = s.isEmpty() ? 1f : speed(s, state);
			CORRECT[i] = !s.isEmpty() && s.isCorrectToolForDrops(state);
			USABLE[i] = !(cfg.toolGuard && ToolGuard.nearlyBroken(s));
		}
		int current = Ui.selected(inv);
		int best = ToolPicker.pick(SPEED, CORRECT, USABLE, current, state.requiresCorrectToolForDrops());
		if (best == current) return false;
		if (before < 0 || chosen != current) before = current;
		chosen = best;
		Ui.select(inv, best);
		return true;
	}

	/** Mining speed with Efficiency (level squared plus one, as in the game). */
	private static float speed(ItemStack stack, BlockState state) {
		float s = stack.getDestroySpeed(state);
		if (s <= 1f) return s;
		for (var e : stack.getEnchantments().entrySet()) {
			if (e.getKey().is(Enchantments.EFFICIENCY)) return s + e.getIntValue() * e.getIntValue() + 1;
		}
		return s;
	}

	public static void onTick(Minecraft client) {
		if (before < 0) return;
		if (client.player == null || client.gameMode == null) {
			reset();
			return;
		}
		Inventory inv = client.player.getInventory();
		if (Ui.selected(inv) != chosen || !NitrogeniumConfig.get().autoToolReturn) {
			reset(); // the player took another slot: nothing to give back
			return;
		}
		if (client.gameMode.isDestroying() || client.options.keyAttack.isDown()) idle = 0;
		else if (++idle >= RETURN_TICKS) {
			Ui.select(inv, before);
			reset();
		}
	}

	public static void reset() {
		before = chosen = -1;
		idle = 0;
	}
}
