package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.inv.InventoryTweaks;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;

/**
 * A drop button pressed by mistake (easy on a touch screen) does not throw a valuable item away:
 * the first press only asks, the second one within a second and a half drops it.
 */
public final class DropGuard {
	private static final DropGate GATE = new DropGate();

	private DropGuard() {
	}

	/** Good tools and armour, enchanted, renamed or rare items, filled shulker boxes. */
	static boolean valuable(ItemStack stack) {
		if (stack.isEmpty()) return false;
		if (ToolGuard.valuable(stack) || stack.isEnchanted() || stack.has(DataComponents.CUSTOM_NAME)) return true;
		var content = stack.get(DataComponents.CONTAINER);
		if (content != null && !content.equals(net.minecraft.world.item.component.ItemContainerContents.EMPTY)) return true;
		return stack.getRarity() == Rarity.RARE || stack.getRarity() == Rarity.EPIC;
	}

	public static void onTick(Minecraft client) {
		GATE.key(client.options.keyDrop.isDown());
	}

	/** The drop key was pressed in the world: true to keep the item. */
	public static boolean refuses(Minecraft client) {
		if (client.player == null) return false;
		ItemStack held = client.player.getMainHandItem();
		if (NitrogeniumConfig.get().dropGuard && valuable(held)) {
			if (!GATE.press(Ui.selected(client.player.getInventory()), System.currentTimeMillis())) {
				Ui.overlay(client, Component.translatable("nitrogenium.drop_guard.again", held.getHoverName()).withStyle(ChatFormatting.GOLD));
				return true;
			}
			Ui.overlay(client, Component.empty()); // the question is answered
		}
		// thrown away on purpose: the hotbar refill must not put the next one into the hand
		InventoryTweaks.onDrop();
		return false;
	}
}
