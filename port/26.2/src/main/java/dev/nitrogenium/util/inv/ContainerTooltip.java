package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** What a tooltip should say and does not: the inside of a box as a picture, what food gives, how much of a tool is left. */
public final class ContainerTooltip {
	private ContainerTooltip() {
	}

	public static void register() {
		ClientTooltipComponentCallback.EVENT.register(data -> data instanceof BoxPicture.Data d ? new BoxPicture(d) : null);
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			if (cfg.containerTooltip && box(stack) != null) lines.removeIf(ContainerTooltip::list);
			if (cfg.itemInfo) more(stack, lines, type.isAdvanced());
		});
	}

	/** The things in it, null if there are none. */
	private static ItemContainerContents box(ItemStack s) {
		ItemContainerContents in = s.get(DataComponents.CONTAINER);
		return in == null || in.equals(ItemContainerContents.EMPTY) ? null : in;
	}

	/** The picture for the tooltip of an item, {@code usual} if there is nothing to show. */
	public static Optional<TooltipComponent> picture(ItemStack s, Optional<TooltipComponent> usual) {
		if (usual.isPresent() || !NitrogeniumConfig.get().containerTooltip) return usual;
		ItemContainerContents in = box(s);
		return in == null ? usual : Optional.of(new BoxPicture.Data(in));
	}

	/** The game's own lines: "Cobblestone x64", "and 3 more". */
	private static boolean list(Component line) {
		return line.getContents() instanceof TranslatableContents t && (t.getKey().startsWith("item.container.") || t.getKey().startsWith("container.shulkerBox."));
	}

	private static void more(ItemStack s, List<Component> lines, boolean advanced) {
		FoodProperties food = s.get(DataComponents.FOOD);
		int at = Math.min(1, lines.size());
		if (food != null) lines.add(at++, Component.translatable("nitrogenium.tooltip.food", food.nutrition(), String.format(Locale.ROOT, "%.1f", food.saturation())).withStyle(ChatFormatting.GOLD));
		// the game says it too, but only with its debug tooltips
		if (s.isDamaged() && !advanced) {
			int most = s.getMaxDamage(), left = most - s.getDamageValue();
			lines.add(at, Component.translatable("nitrogenium.tooltip.wear", left, most).withStyle(left * 5 < most ? ChatFormatting.RED : left * 2 < most ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
		}
	}

	public static void reset() {
		BoxPicture.forget();
	}
}
