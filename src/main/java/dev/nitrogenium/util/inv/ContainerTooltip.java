package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lists what a shulker box (or any item carrying container contents) holds, grouped by item:
 * "Cobblestone ×192". Vanilla shows five stacks and "and N more" without totals.
 */
public final class ContainerTooltip {
	private static final int MAX_LINES = 8;

	private ContainerTooltip() {
	}

	// Tooltips are rebuilt every frame while the item is hovered: the grouped lines are kept for the
	// last container (contents are immutable, so the same component means the same lines) and the
	// language they were made in.
	private static ItemContainerContents lastContainer;
	private static String lastLanguage;
	private static List<Component> lastLines = List.of();

	public static void register() {
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			if (!NitrogeniumConfig.get().containerTooltip) return;
			ItemContainerContents container = stack.get(DataComponents.CONTAINER);
			if (container == null) return;
			List<Component> ours = linesFor(container);
			if (ours.isEmpty()) return;
			// replace vanilla's own contents lines (they follow the name), keep everything else
			lines.removeIf(ContainerTooltip::isVanillaContentsLine);
			lines.addAll(Math.min(1, lines.size()), ours);
		});
	}

	/** Leaving the world: no item contents kept. */
	public static void reset() {
		lastContainer = null;
		lastLanguage = null;
		lastLines = List.of();
	}

	private static List<Component> linesFor(ItemContainerContents container) {
		String language = net.minecraft.client.Minecraft.getInstance().getLanguageManager().getSelected();
		if (language.equals(lastLanguage) && (container == lastContainer || container.equals(lastContainer))) return lastLines;
		Map<Item, Integer> totals = new LinkedHashMap<>();
		Map<Item, ItemStack> first = new LinkedHashMap<>();
		for (ItemStack s : (Iterable<ItemStack>) container.nonEmptyItemCopyStream()::iterator) {
			totals.merge(s.getItem(), s.getCount(), Integer::sum);
			first.putIfAbsent(s.getItem(), s);
		}
		List<Component> ours = new ArrayList<>();
		int shown = 0;
		for (Map.Entry<Item, Integer> e : totals.entrySet()) {
			if (shown++ == MAX_LINES) {
				ours.add(Component.translatable("nitrogenium.tooltip.more", totals.size() - MAX_LINES).withStyle(ChatFormatting.GRAY));
				break;
			}
			ours.add(Component.literal("\u2022 ").withStyle(ChatFormatting.DARK_GRAY)
					.append(first.get(e.getKey()).getHoverName().copy().withStyle(ChatFormatting.GRAY))
					.append(Component.literal(" \u00d7" + e.getValue()).withStyle(ChatFormatting.WHITE)));
		}
		lastContainer = container;
		lastLanguage = language;
		lastLines = List.copyOf(ours);
		return lastLines;
	}

	/** Vanilla's "Cobblestone x64" / "and 3 more..." lines, replaced by the grouped list. */
	private static boolean isVanillaContentsLine(Component line) {
		if (!(line.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t)) return false;
		String key = t.getKey();
		return key.startsWith("item.container.") || key.startsWith("container.shulkerBox.");
	}
}
