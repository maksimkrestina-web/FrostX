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
	// by item and stage, never by stack: the server sends a new stack object after every use, and
	// comparing objects repeated the warning on every single hit
	private static final net.minecraft.world.item.Item[] warnedItem = new net.minecraft.world.item.Item[SLOTS.length];
	private static final int[] warnedStage = new int[SLOTS.length];
	private static final long[] warnedAt = new long[SLOTS.length];
	private static int aliveTicks;

	private Reminders() {
	}

	/** 0 = fine, 1 = running low (5 % or 5 uses), 2 = about to break (1 % or 2 uses). */
	static int stage(int left, int max) {
		return left <= Math.max(2, max / 100) ? 2 : left <= Math.max(5, max / 20) ? 1 : 0;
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
			String dim = client.level.dimension().location().toString();
			cfg.lastDeathX = p.getX();
			cfg.lastDeathY = p.getY();
			cfg.lastDeathZ = p.getZ();
			cfg.lastDeathDimension = dim;
			NitrogeniumConfig.save();
			String coords = p.getX() + " " + p.getY() + " " + p.getZ();
			MutableComponent msg = Component.translatable("nitrogenium.death.message",
					Component.literal(coords).withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE)
							.withStyle(s -> s.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, coords))),
					Component.translatableWithFallback("nitrogenium.dimension." + dim.substring(dim.indexOf(':') + 1).replace('/', '.'), dim));
			client.gui.getChat().addMessage(msg.withStyle(ChatFormatting.GRAY));
		}
		wasDead = dead;
		aliveTicks = dead ? 0 : aliveTicks + 1;
		// back at the place of death: the reminder in the info panel has done its job
		if (aliveTicks > 40 && cfg.lastDeathDimension != null
				&& client.player.distanceToSqr(cfg.lastDeathX + 0.5, cfg.lastDeathY, cfg.lastDeathZ + 0.5) < 16
				&& cfg.lastDeathDimension.equals(dev.nitrogenium.util.map.Waypoints.dimension(client))) {
			cfg.lastDeathDimension = null;
			NitrogeniumConfig.save();
		}

		if (cfg.durabilityWarning && !dead) {
			for (int i = 0; i < SLOTS.length; i++) {
				ItemStack stack = client.player.getItemBySlot(SLOTS[i]);
				if (!stack.isDamageableItem()) {
					warnedItem[i] = null;
					warnedStage[i] = 0;
					continue;
				}
				if (warnedItem[i] != stack.getItem()) {
					warnedItem[i] = stack.getItem();
					warnedStage[i] = 0;
				}
				int left = stack.getMaxDamage() - stack.getDamageValue();
				int stage = stage(left, stack.getMaxDamage());
				long now = System.currentTimeMillis();
				// scrolling past a worn tool in the hotbar warns once per half minute, "about to break" always
				if (stage > warnedStage[i] && (stage == 2 || now - warnedAt[i] > 30_000)) {
					warnedAt[i] = now;
					Ui.overlay(client, Component.translatable("nitrogenium.durability.warning",
							stack.getHoverName(), left).withStyle(stage == 2 ? ChatFormatting.RED : ChatFormatting.GOLD));
					if (stage == 2) Ui.sound(client, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS, 0.7f);
				}
				warnedStage[i] = stage;
			}
		}
	}
}
