package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Stops digging when a good tool has only a few strokes left, so that it can be mended. Sneaking digs on; a fight is never stopped. */
public final class ToolGuard {
	private static long said;

	private ToolGuard() {
	}

	/** Worth mending: enchanted, or tougher than iron. */
	public static boolean valuable(ItemStack s) {
		return s.isDamageableItem() && (s.isEnchanted() || s.getMaxDamage() > 400);
	}

	public static boolean nearlyBroken(ItemStack s) {
		return valuable(s) && s.getMaxDamage() - s.getDamageValue() <= NitrogeniumConfig.get().toolGuardUses;
	}

	/** Before a stroke; true if it is not to be. */
	public static boolean blocks(Minecraft client, BlockPos pos) {
		if (!NitrogeniumConfig.get().toolGuard || client.player == null || client.level == null || client.player.getAbilities().instabuild || client.player.isShiftKeyDown()) return false;
		ItemStack held = client.player.getMainHandItem();
		// grass and torches cost nothing
		if (!nearlyBroken(held) || client.level.getBlockState(pos).getDestroySpeed(client.level, pos) == 0f) return false;
		long now = System.currentTimeMillis();
		if (now - said > 1500) {
			said = now;
			Ui.overlay(client, Component.translatable("nitrogenium.tool_guard.stopped", held.getHoverName(), held.getMaxDamage() - held.getDamageValue()).withStyle(ChatFormatting.GOLD));
		}
		return true;
	}
}
