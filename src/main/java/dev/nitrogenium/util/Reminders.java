package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

/** Death coordinates and low-durability warnings (client tick). */
public final class Reminders {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD,
			EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static boolean wasDead;
	private static final ItemStack[] warned = new ItemStack[SLOTS.length];

	private Reminders() {
	}

	public static void onTick(MinecraftClient client) {
		if (client.player == null || client.world == null) {
			wasDead = false;
			return;
		}
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean dead = client.player.isDead();
		if (dead && !wasDead && cfg.deathCoordinates) {
			BlockPos p = client.player.getBlockPos();
			String dim = client.world.getRegistryKey().getValue().toString();
			cfg.lastDeathX = p.getX();
			cfg.lastDeathY = p.getY();
			cfg.lastDeathZ = p.getZ();
			cfg.lastDeathDimension = dim;
			NitrogeniumConfig.save();
			String coords = p.getX() + " " + p.getY() + " " + p.getZ();
			MutableText msg = Text.translatable("nitrogenium.death.message",
					Text.literal(coords).formatted(Formatting.AQUA, Formatting.UNDERLINE)
							.styled(s -> s.withClickEvent(new ClickEvent.CopyToClipboard(coords))),
					Text.translatableWithFallback("nitrogenium.dimension." + dim.substring(dim.indexOf(':') + 1).replace('/', '.'), dim));
			client.inGameHud.getChatHud().addMessage(msg.formatted(Formatting.GRAY));
		}
		wasDead = dead;

		if (cfg.durabilityWarning && !dead) {
			for (int i = 0; i < SLOTS.length; i++) {
				ItemStack stack = client.player.getEquippedStack(SLOTS[i]);
				if (!stack.isDamageable()) {
					warned[i] = null;
					continue;
				}
				int left = stack.getMaxDamage() - stack.getDamage();
				boolean low = left <= Math.max(5, stack.getMaxDamage() / 20);
				if (low && warned[i] != stack) {
					warned[i] = stack;
					client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.durability.warning",
							stack.getName(), left).formatted(Formatting.RED), false);
				} else if (!low && warned[i] == stack) {
					warned[i] = null;
				}
			}
		}
	}
}
