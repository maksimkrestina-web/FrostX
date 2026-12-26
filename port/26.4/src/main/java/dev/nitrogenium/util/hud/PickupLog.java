package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;

/**
 * What has just been picked up, and how many of it there are now. From the game's own word about it, so moving things around in
 * chests is never counted. The same thing adds up in its line, which jumps a little when it does.
 */
public final class PickupLog {
	private static final long STAYS = 4000;
	private static final int MOST = 6, ROW = 19;

	private static final class Row {
		final ItemStack icon;
		final String name;
		int count, total = -1, plusW, nameW, totalW;
		String plus = "", all = "";
		long at;
		/** Comes in from 0 to 1; jumps from 1 to 0 when more comes. */
		float there, jump, y = -1f;

		Row(ItemStack icon) {
			this.icon = icon;
			name = icon.getHoverName().getString();
		}

		void lay(Font font) {
			plus = "+" + count;
			all = total > count ? total + "" : "";
			plusW = font.width(plus);
			nameW = font.width(name);
			totalW = all.isEmpty() ? 0 : font.width(all) + 6;
		}

		int width() {
			return 22 + plusW + 4 + nameW + totalW + 5;
		}
	}

	private static final ArrayList<Row> ROWS = new ArrayList<>();
	private static int ticks;
	private static long last;
	private static Row sample;

	private PickupLog() {
	}

	/** Game thread, while the thing still lies there. */
	public static void onPickup(Minecraft client, int entity, int by, int amount) {
		if (!NitrogeniumConfig.get().pickupLog || client.player == null || client.level == null) return;
		if (by != client.player.getId() || !(client.level.getEntity(entity) instanceof ItemEntity e)) return;
		ItemStack s = e.getItem();
		if (s.isEmpty() || amount <= 0) return;
		Row row = null;
		for (Row r : ROWS) if (ItemStack.isSameItemSameComponents(r.icon, s)) row = r;
		if (row == null) ROWS.add(row = new Row(s.copyWithCount(1)));
		row.count += amount;
		row.at = System.currentTimeMillis();
		row.jump = 1f;
		while (ROWS.size() > MOST) ROWS.remove(0);
		row.lay(client.font);
	}

	/** The inventory follows a moment later: the sums are looked up while lines are shown. */
	public static void onTick(Minecraft client) {
		if (ROWS.isEmpty() || client.player == null || ++ticks % 5 != 0) return;
		Inventory inv = client.player.getInventory();
		for (Row r : ROWS) {
			int n = 0;
			for (int i = 0; i < inv.getContainerSize(); i++) if (ItemStack.isSameItemSameComponents(inv.getItem(i), r.icon)) n += inv.getItem(i).getCount();
			if (n == r.total) continue;
			r.total = n;
			r.lay(client.font);
		}
	}

	/** Lines on the screen. */
	public static int size() {
		return ROWS.size();
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (ROWS.isEmpty() && !HudLayout.editing) return;
		long now = System.currentTimeMillis(), nano = System.nanoTime();
		float dt = Math.min(0.1f, (nano - last) / 1e9f);
		last = nano;
		Font font = client.font;
		boolean none = ROWS.isEmpty();
		if (none) {
			if (sample == null) {
				sample = new Row(new ItemStack(Items.COBBLESTONE));
				sample.count = 12;
				sample.total = 140;
				sample.lay(font);
			}
			sample.at = now;
			ROWS.add(sample);
		}
		int w = 0, n = ROWS.size();
		for (Row r : ROWS) w = Math.max(w, r.width());
		int h = n * ROW, sw = HudLayout.scaled(w), sh = HudLayout.scaled(h);
		int[] at = HudLayout.begin(c, HudLayout.Panel.PICKUPS, c.guiWidth() - sw - 4, c.guiHeight() - sh - HudLayout.up(HudLayout.Panel.PICKUPS, 28, sh), w, h);
		boolean right = at[0] + at[2] / 2 > c.guiWidth() / 2;
		for (int i = 0; i < n; i++) {
			Row r = ROWS.get(i);
			boolean leaves = now - r.at > STAYS;
			r.there = CryoTheme.approach(r.there, leaves ? 0f : 1f, leaves ? 11f : 15f, dt);
			r.jump = CryoTheme.approach(r.jump, 0f, 7f, dt);
			r.y = r.y < 0f ? i * ROW : CryoTheme.approach(r.y, i * ROW, 16f, dt);
			float a = r.there, way = (1f - CryoTheme.easeOutCubic(a)) * 40f;
			if (a < 0.05f) continue;
			int rw = r.width();
			Ui.push(c);
			Ui.move(c, right ? w - rw + way : -way, r.y);
			CryoTheme.glass(c, 0, 0, rw, ROW - 2, CryoTheme.fade(HudLayout.bg(0x9C000000 | Theme.base()), a), CryoTheme.fade(HudLayout.border(CryoTheme.lerpColor(0x3C000000 | Theme.accent(), 0xFF000000 | Theme.bright(), r.jump)), a));
			c.fill(right ? rw - 1 : 0, 2, right ? rw : 1, ROW - 4, CryoTheme.fade(HudLayout.border(0xE0000000 | Theme.accent()), a));
			if (a > 0.4f) Ui.item(c, r.icon, 3, 0);
			Ui.text(c, font, r.plus, 22, Math.round(5 - r.jump * 2f), CryoTheme.fade(CryoTheme.lerpColor(0xFF6EDC9A, 0xFFFFFFFF, r.jump), a), true);
			Ui.text(c, font, r.name, 26 + r.plusW, 5, CryoTheme.fade(0xFFE6F2FF, a), true);
			if (r.totalW > 0) Ui.text(c, font, r.all, 32 + r.plusW + r.nameW, 5, CryoTheme.fade(0xFF94A3B8, a), true);
			Ui.pop(c);
		}
		HudLayout.end(c);
		if (none) ROWS.clear();
		else ROWS.removeIf(r -> now - r.at > STAYS && r.there < 0.05f);
	}

	public static void reset() {
		ROWS.clear();
		sample = null;
	}
}
