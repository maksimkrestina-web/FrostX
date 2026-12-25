package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.inv.InventoryTweaks;
import dev.nitrogenium.util.inv.SlotLocks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemContainerContents;

/** A drop key pressed by mistake does not throw good things away: the first press only asks. What lies in a locked slot stays anyway. */
public final class DropGuard {
	private static final DropGate GATE = new DropGate();

	private DropGuard() {
	}

	/** Good tools and armour, what is enchanted, renamed or rare, boxes with something in them. */
	static boolean valuable(ItemStack s) {
		if (s.isEmpty()) return false;
		if (ToolGuard.valuable(s) || s.isEnchanted() || s.has(DataComponents.CUSTOM_NAME)) return true;
		ItemContainerContents in = s.get(DataComponents.CONTAINER);
		return in != null && !in.equals(ItemContainerContents.EMPTY) || s.getRarity() == Rarity.RARE || s.getRarity() == Rarity.EPIC;
	}

	public static void onTick(Minecraft client) {
		GATE.key(client.options.keyDrop.isDown());
	}

	/** The key was pressed in the world; true if nothing falls. */
	public static boolean refuses(Minecraft client) {
		if (client.player == null) return false;
		ItemStack held = client.player.getMainHandItem();
		int slot = Ui.selected(client.player.getInventory());
		if (!held.isEmpty() && SlotLocks.locked(slot)) {
			Ui.overlay(client, Component.translatable("nitrogenium.drop_guard.locked").withStyle(ChatFormatting.GOLD));
			return true;
		}
		if (NitrogeniumConfig.get().dropGuard && valuable(held)) {
			if (!GATE.press(slot, System.currentTimeMillis())) {
				Ui.overlay(client, Component.translatable("nitrogenium.drop_guard.again", held.getHoverName()).withStyle(ChatFormatting.GOLD));
				return true;
			}
			Ui.overlay(client, Component.empty()); // answered
		}
		// thrown away on purpose: the next one is not put into the hand
		InventoryTweaks.onDrop();
		return false;
	}
}
