package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.Ui;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * What was just picked up: "+12 Cobblestone (140)", the number in brackets being the total in the
 * inventory. Comes from the game's own pickup message, so moving items around in chests is never
 * counted, and nothing is compared every tick. The same item adds up in one row.
 */
public final class PickupLog {
	private static final long SHOW_MS = 4000, FADE_MS = 500;
	private static final int MAX_ROWS = 6, ROW = 18;

	private static final class Row {
		final ItemStack icon;
		int count, total = -1;
		long at;
		Component text;
		int width;

		Row(ItemStack icon) {
			this.icon = icon;
		}
	}

	private static final ArrayList<Row> ROWS = new ArrayList<>();
	private static int ticks;
	private static Row sample;

	private PickupLog() {
	}

	/** Game thread, before the entity disappears. */
	public static void onPickup(Minecraft client, int entityId, int playerId, int amount) {
		if (!NitrogeniumConfig.get().pickupLog || client.player == null || client.level == null) return;
		if (playerId != client.player.getId() || !(client.level.getEntity(entityId) instanceof ItemEntity e)) return;
		ItemStack stack = e.getItem();
		if (stack.isEmpty() || amount <= 0) return;
		add(client, stack, amount);
	}

	private static void add(Minecraft client, ItemStack stack, int amount) {
		Row row = null;
		for (int i = 0; i < ROWS.size() && row == null; i++) {
			if (ItemStack.isSameItemSameComponents(ROWS.get(i).icon, stack)) row = ROWS.remove(i);
		}
		if (row == null) row = new Row(stack.copyWithCount(1));
		row.count += amount;
		row.at = System.currentTimeMillis();
		ROWS.add(row);
		while (ROWS.size() > MAX_ROWS) ROWS.remove(0);
		layout(client, row);
	}

	private static void layout(Minecraft client, Row row) {
		String total = row.total > row.count ? " (" + row.total + ")" : "";
		row.text = Component.literal("+" + row.count + " ").withStyle(net.minecraft.ChatFormatting.GREEN)
				.append(row.icon.getHoverName().copy().withStyle(net.minecraft.ChatFormatting.WHITE))
				.append(Component.literal(total).withStyle(net.minecraft.ChatFormatting.GRAY));
		row.width = client.font.width(row.text);
	}

	/** The inventory follows the pickup message a moment later: totals are refreshed while rows are shown. */
	public static void onTick(Minecraft client) {
		if (ROWS.isEmpty() || client.player == null || ++ticks % 5 != 0) return;
		long now = System.currentTimeMillis();
		ROWS.removeIf(r -> now - r.at > SHOW_MS);
		Inventory inv = client.player.getInventory();
		for (Row r : ROWS) {
			int total = 0;
			for (int i = 0; i < inv.getContainerSize(); i++) {
				ItemStack s = inv.getItem(i);
				if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, r.icon)) total += s.getCount();
			}
			if (total != r.total) {
				r.total = total;
				layout(client, r);
			}
		}
	}

	/** Number of rows on screen. */
	public static int size() {
		return ROWS.size();
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (ROWS.isEmpty() && !HudLayout.editing) return;
		Font font = client.font;
		int n = Math.max(1, ROWS.size()), w = 0;
		if (ROWS.isEmpty()) {
			if (sample == null) {
				sample = new Row(new ItemStack(Items.COBBLESTONE));
				sample.count = 12;
				sample.total = 140;
			}
			sample.at = System.currentTimeMillis();
			layout(client, sample);
			w = sample.width;
		}
		for (Row r : ROWS) w = Math.max(w, r.width);
		w += 25;
		int h = n * ROW + 2;
		int defX = c.guiWidth() - HudLayout.scaled(w) - 4;
		int defY = c.guiHeight() - HudLayout.scaled(h) - 44;
		HudLayout.begin(c, HudLayout.Panel.PICKUPS, defX, defY, w, h);
		long now = System.currentTimeMillis();
		for (int i = 0; i < n; i++) {
			Row r = ROWS.isEmpty() ? sample : ROWS.get(i);
			long left = SHOW_MS - (now - r.at);
			if (left <= 0) continue;
			float a = Math.min(1f, left / (float) FADE_MS);
			int y = 1 + i * ROW, x = w - r.width - 25;
			CryoTheme.glass(c, x, y, r.width + 25, ROW - 1, CryoTheme.fade(HudLayout.bg(0x8C0B1017), a),
					CryoTheme.fade(HudLayout.border(CryoTheme.BORDER), a));
			if (a > 0.5f) Ui.item(c, r.icon, x + 2, y);
			// below about 4/255 the font renderer treats alpha as opaque
			Ui.text(c, font, r.text, x + 21, y + 4, ((int) (Math.max(0.05f, a) * 255) << 24) | 0xFFFFFF, true);
		}
		HudLayout.end(c);
	}

	public static void reset() {
		ROWS.clear();
		sample = null;
	}
}
