package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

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
	private static ContainerComponent lastContainer;
	private static String lastLanguage;
	private static List<Text> lastLines = List.of();

	public static void register() {
		ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
			if (!NitrogeniumConfig.get().containerTooltip) return;
			ContainerComponent container = stack.get(DataComponentTypes.CONTAINER);
			if (container == null) return;
			List<Text> ours = linesFor(container);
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

	private static List<Text> linesFor(ContainerComponent container) {
		String language = net.minecraft.client.MinecraftClient.getInstance().getLanguageManager().getLanguage();
		if (language.equals(lastLanguage) && (container == lastContainer || container.equals(lastContainer))) return lastLines;
		Map<Item, Integer> totals = new LinkedHashMap<>();
		Map<Item, ItemStack> first = new LinkedHashMap<>();
		for (ItemStack s : container.iterateNonEmpty()) {
			totals.merge(s.getItem(), s.getCount(), Integer::sum);
			first.putIfAbsent(s.getItem(), s);
		}
		List<Text> ours = new ArrayList<>();
		int shown = 0;
		for (Map.Entry<Item, Integer> e : totals.entrySet()) {
			if (shown++ == MAX_LINES) {
				ours.add(Text.translatable("nitrogenium.tooltip.more", totals.size() - MAX_LINES).formatted(Formatting.GRAY));
				break;
			}
			ours.add(Text.literal("\u2022 ").formatted(Formatting.DARK_GRAY)
					.append(first.get(e.getKey()).getName().copy().formatted(Formatting.GRAY))
					.append(Text.literal(" \u00d7" + e.getValue()).formatted(Formatting.WHITE)));
		}
		lastContainer = container;
		lastLanguage = language;
		lastLines = List.copyOf(ours);
		return lastLines;
	}

	/** Vanilla's "Cobblestone x64" / "and 3 more..." lines, replaced by the grouped list. */
	private static boolean isVanillaContentsLine(Text line) {
		if (!(line.getContent() instanceof net.minecraft.text.TranslatableTextContent t)) return false;
		String key = t.getKey();
		return key.startsWith("item.container.") || key.startsWith("container.shulkerBox.");
	}
}
