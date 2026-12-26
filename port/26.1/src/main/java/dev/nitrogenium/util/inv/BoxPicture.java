package dev.nitrogenium.util.inv;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;

/** The inside of a box: the same things put together, most of them first, nine in a row; below how full it is. */
public final class BoxPicture implements ClientTooltipComponent {
	public record Data(ItemContainerContents in) implements TooltipComponent {
	}

	private static final int CELL = 18;
	/** A tooltip is made anew in every frame: what belongs to the last box is kept. */
	private static ItemContainerContents last;
	private static List<ItemStack> things = List.of();
	private static int slots;

	public BoxPicture(Data d) {
		if (d.in == last || d.in.equals(last)) return;
		last = d.in;
		List<ItemStack> all = new ArrayList<>();
		slots = 0;
		for (ItemStack s : (Iterable<ItemStack>) d.in.nonEmptyItemCopyStream()::iterator) {
			slots++;
			ItemStack same = null;
			for (ItemStack t : all) if (ItemStack.isSameItemSameComponents(t, s)) same = t;
			if (same == null) all.add(s.copy());
			else same.grow(s.getCount());
		}
		all.sort((a, b) -> b.getCount() - a.getCount());
		things = all;
	}

	static void forget() {
		last = null;
		things = List.of();
	}

	private static int rows() {
		return (things.size() + 8) / 9;
	}

	@Override
	public int getHeight(Font font) {
		return rows() * CELL + 9;
	}

	@Override
	public int getWidth(Font font) {
		return Math.min(9, Math.max(4, things.size())) * CELL;
	}

	@Override
	public void extractImage(Font font, int x, int y, int w, int h, GuiGraphicsExtractor c) {
		int wide = getWidth(font) / CELL;
		for (int i = 0; i < Math.max(things.size(), rows() * wide); i++) {
			int cx = x + i % wide * CELL, cy = y + i / wide * CELL;
			if (i / wide >= rows()) break;
			CryoTheme.glass(c, cx, cy, CELL, CELL, 0x66060A10, 0x40000000 | CryoTheme.CYAN & 0xffffff);
			if (i >= things.size()) continue;
			ItemStack s = things.get(i);
			Ui.item(c, s, cx + 1, cy + 1);
			if (s.getCount() == 1) Ui.itemMarks(c, font, s, cx + 1, cy + 1);
			else number(c, font, s.getCount(), cx + CELL, cy + CELL);
		}
		int top = y + rows() * CELL + 2, full = (getWidth(font) - 2) * Math.min(27, slots) / 27;
		c.fill(x + 1, top, x + getWidth(font) - 1, top + 2, 0x50A5C4DD);
		c.fill(x + 1, top, x + 1 + full, top + 2, slots >= 27 ? 0xFFF7C35F : 0xFF000000 | CryoTheme.CYAN);
	}

	/** Sums can be large: they get smaller letters. */
	private static void number(GuiGraphicsExtractor c, Font font, int n, int right, int bottom) {
		Component t = Component.literal(n < 1000 ? n + "" : n / 100 / 10f + "k");
		float k = n < 100 ? 1f : 0.75f;
		Ui.push(c);
		Ui.move(c, right - font.width(t) * k, bottom - 8 * k);
		Ui.grow(c, k, k);
		Ui.text(c, font, t, 0, 0, 0xFFFFFFFF, true);
		Ui.pop(c);
	}
}
