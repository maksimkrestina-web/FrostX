package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Keeps a good tool from breaking: with only a few uses left it stops digging, so the tool can be
 * repaired. Applies to enchanted tools and to anything tougher than iron; sneaking digs anyway.
 * Fighting is never blocked.
 */
public final class ToolGuard {
	private static long lastMessage;

	private ToolGuard() {
	}

	/** Worth keeping: enchanted, or more durable than iron (diamond, netherite, elytra, trident is not). */
	public static boolean valuable(ItemStack stack) {
		return stack.isDamageableItem() && (stack.isEnchanted() || stack.getMaxDamage() > 400);
	}

	/** True when the tool is good and nearly broken. */
	public static boolean nearlyBroken(ItemStack stack) {
		return valuable(stack) && stack.getMaxDamage() - stack.getDamageValue() <= NitrogeniumConfig.get().toolGuardUses;
	}

	/** Before a block is dug: true to stop it. */
	public static boolean blocks(Minecraft client, BlockPos pos) {
		if (!NitrogeniumConfig.get().toolGuard || client.player == null || client.level == null) return false;
		if (client.player.getAbilities().instabuild || client.player.isShiftKeyDown()) return false;
		ItemStack held = client.player.getMainHandItem();
		if (!nearlyBroken(held)) return false;
		// blocks that break at once (grass, torches) cost no durability
		if (client.level.getBlockState(pos).getDestroySpeed(client.level, pos) == 0f) return false;
		long now = System.currentTimeMillis();
		if (now - lastMessage > 1500) {
			lastMessage = now;
			Ui.overlay(client, Component.translatable("nitrogenium.tool_guard.stopped", held.getHoverName(),
					held.getMaxDamage() - held.getDamageValue()).withStyle(ChatFormatting.GOLD));
		}
		return true;
	}
}
