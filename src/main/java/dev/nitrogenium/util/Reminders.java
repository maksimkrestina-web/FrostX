package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Death coordinates and low-durability warnings (client tick). */
public final class Reminders {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD,
			EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static boolean wasDead;
	private static final ItemStack[] warned = new ItemStack[SLOTS.length];

	private Reminders() {
	}

	public static void onTick(Minecraft client) {
		if (client.player == null || client.level == null) {
			wasDead = false;
			return;
		}
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean dead = client.player.isDeadOrDying();
		if (dead && !wasDead && cfg.deathCoordinates) {
			BlockPos p = client.player.blockPosition();
			String dim = client.level.dimension().identifier().toString();
			cfg.lastDeathX = p.getX();
			cfg.lastDeathY = p.getY();
			cfg.lastDeathZ = p.getZ();
			cfg.lastDeathDimension = dim;
			NitrogeniumConfig.save();
			String coords = p.getX() + " " + p.getY() + " " + p.getZ();
			MutableComponent msg = Component.translatable("nitrogenium.death.message",
					Component.literal(coords).withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE)
							.withStyle(s -> s.withClickEvent(new ClickEvent.CopyToClipboard(coords))),
					Component.translatableWithFallback("nitrogenium.dimension." + dim.substring(dim.indexOf(':') + 1).replace('/', '.'), dim));
			client.gui.hud.getChat().addClientSystemMessage(msg.withStyle(ChatFormatting.GRAY));
		}
		wasDead = dead;

		if (cfg.durabilityWarning && !dead) {
			for (int i = 0; i < SLOTS.length; i++) {
				ItemStack stack = client.player.getItemBySlot(SLOTS[i]);
				if (!stack.isDamageableItem()) {
					warned[i] = null;
					continue;
				}
				int left = stack.getMaxDamage() - stack.getDamageValue();
				boolean low = left <= Math.max(5, stack.getMaxDamage() / 20);
				if (low && warned[i] != stack) {
					warned[i] = stack;
					client.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.durability.warning",
							stack.getHoverName(), left).withStyle(ChatFormatting.RED), false);
				} else if (!low && warned[i] == stack) {
					warned[i] = null;
				}
			}
		}
	}
}
