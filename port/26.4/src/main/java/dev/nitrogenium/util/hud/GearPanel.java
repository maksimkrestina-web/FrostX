package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.hud.Card;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What one wears and holds: how much of it is left, how many more there are, and arrows for a bow. */
public final class GearPanel {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
	private static final Card CARD = new Card(HudLayout.Panel.DURABILITY);
	private static int tick = -1;
	private static long known;
	private static ItemStack arrow = ItemStack.EMPTY;

	private GearPanel() {
	}

	static int color(float left) {
		return left > 0.5f ? 0xFF6EDC9A : left > 0.2f ? 0xFFF7C35F : 0xFFFF6B78;
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		boolean on = NitrogeniumConfig.get().durabilityHud;
		if (on && client.player.tickCount != tick) {
			tick = client.player.tickCount;
			look(client, client.player);
		}
		if (!CARD.step(on && !CARD.isEmpty())) return;
		int w = HudLayout.scaled(CARD.width()), h = HudLayout.scaled(CARD.height());
		CARD.draw(c, client.font, c.guiWidth() - w - 4, HudLayout.down(HudLayout.Panel.DURABILITY, true, (c.guiHeight() - h) / 2, h));
	}

	private static int left(ItemStack s) {
		return s.getMaxDamage() - s.getDamageValue();
	}

	private static void look(Minecraft client, LocalPlayer p) {
		boolean percent = NitrogeniumConfig.get().gearPercent;
		ItemStack held = p.getMainHandItem();
		boolean bow = held.is(Items.BOW) || held.is(Items.CROSSBOW), stack = !bow && !held.isEmpty() && held.isStackable();
		int more = bow || stack ? count(p.getInventory(), held, bow) : 0;
		long h = more * 31L + (percent ? 1 : 0) + (bow ? 2 : 0) + (HudLayout.editing ? 4 : 0);
		for (EquipmentSlot slot : SLOTS) {
			ItemStack s = p.getItemBySlot(slot);
			h = h * 1_000_003L + (s.isDamageableItem() || slot == EquipmentSlot.MAINHAND ? System.identityHashCode(s.getItem()) * 4099L + s.getDamageValue() : 0);
		}
		if (h == known && !CARD.isEmpty()) return;
		known = h;
		CARD.clear();
		for (EquipmentSlot slot : SLOTS) {
			ItemStack s = p.getItemBySlot(slot);
			if (!s.isDamageableItem()) continue;
			float part = (float) left(s) / Math.max(1, s.getMaxDamage());
			CARD.line(null, 0, Component.literal(percent ? Math.round(part * 100) + "%" : left(s) + "").withStyle(t -> t.withColor(color(part) & 0xffffff))).item(s).bar(part, color(part));
		}
		if (bow && arrow.isEmpty()) arrow = new ItemStack(Items.ARROW);
		if (bow || stack) CARD.line(null, 0, Component.literal(more + "").withStyle(t -> t.withColor(more == 0 ? 0xFF6B78 : 0xE6F2FF))).item(bow ? arrow : held);
		if (CARD.isEmpty() && HudLayout.editing) CARD.line(null, 0, Component.translatable("nitrogenium.editor.sample_durability"));
		CARD.done(client.font);
	}

	private static int count(Inventory inv, ItemStack held, boolean arrows) {
		int n = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (!s.isEmpty() && (arrows ? s.is(ItemTags.ARROWS) : ItemStack.isSameItemSameComponents(s, held))) n += s.getCount();
		}
		return n;
	}

	public static void reset() {
		CARD.forget();
		tick = -1;
		known = 0;
	}
}
