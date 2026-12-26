package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.mixin.inv.HandledScreenAccessor;
import dev.nitrogenium.util.Ui;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.Locale;

/** Finds things in a chest: a field above the window, and whatever does not fit its words goes dark. Looks into boxes too. */
public final class ChestSearch {
	private static EditBox field;
	private static AbstractContainerScreen<?> window;
	private static String words = "";
	/** The field was shown or hidden: who gets the keys is decided when the click is over, for the window gives them to the button. */
	private static boolean focus;

	private ChestSearch() {
	}

	/** A window with a chest has been laid out. */
	static void opened(Minecraft client, AbstractContainerScreen<?> w) {
		if (!NitrogeniumConfig.get().chestSearch) return;
		boolean again = window == w && field != null && Ui.shown(field);
		String before = again ? words : "";
		HandledScreenAccessor at = (HandledScreenAccessor) w;
		window = w;
		field = new EditBox(client.font, at.nitrogenium$x() + 4, at.nitrogenium$y() - 13, at.nitrogenium$backgroundWidth() - 8, 10, Component.translatable("nitrogenium.inv.search"));
		field.setBordered(false);
		field.setMaxLength(40);
		field.setHint(Component.translatable("nitrogenium.inv.search").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
		field.setResponder(s -> words = s.trim().toLowerCase(Locale.ROOT));
		field.setValue(before);
		words = before;
		Ui.show(field, again);
		field.active = again;
		Screens.getWidgets(w).add(field);
		// while one writes, no letter closes the window or drops a thing
		ScreenKeyboardEvents.allowKeyPress(w).register((screen, key) -> {
			if (field == null || !Ui.shown(field) || !field.isFocused()) return true;
			if (key.key() == InputConstants.KEY_ESCAPE) {
				toggle();
				return false;
			}
			field.keyPressed(key);
			return false;
		});
		ScreenEvents.beforeExtract(w).register((screen, c, mouseX, mouseY, delta) -> frame(c));
		ScreenEvents.remove(w).register(screen -> {
			if (window == screen) forget();
		});
	}

	private static void frame(GuiGraphicsExtractor c) {
		if (focus && field != null && window != null) {
			focus = false;
			window.setFocused(Ui.shown(field) ? field : null);
			field.setFocused(Ui.shown(field));
		}
		if (field == null || !Ui.shown(field)) return;
		CryoTheme.glass(c, field.getX() - 4, field.getY() - 4, field.getWidth() + 8, 15, CryoTheme.PANEL, field.isFocused() ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
	}

	/** Shows or hides the field; true if it is there now. */
	static boolean toggle() {
		if (field == null) return false;
		boolean on = !Ui.shown(field);
		Ui.show(field, on);
		field.active = on;
		field.setValue("");
		focus = true;
		return on;
	}

	static boolean finds(ItemStack s) {
		return words.isEmpty() || fits(s, true);
	}

	private static boolean fits(ItemStack s, boolean inside) {
		if (s.isEmpty()) return false;
		String name = s.getHoverName().getString().toLowerCase(Locale.ROOT);
		if (name.contains(words) || BuiltInRegistries.ITEM.getKey(s.getItem()).getPath().replace('_', ' ').contains(words)) return true;
		for (var e : s.getOrDefault(DataComponents.STORED_ENCHANTMENTS, s.getEnchantments()).keySet()) if (e.value().description().getString().toLowerCase(Locale.ROOT).contains(words)) return true;
		ItemContainerContents in = inside ? s.get(DataComponents.CONTAINER) : null;
		if (in != null) for (ItemStack t : (Iterable<ItemStack>) in.nonEmptyItemCopyStream()::iterator) if (fits(t, false)) return true;
		return false;
	}

	/** Over a slot, after its item. */
	public static void draw(GuiGraphicsExtractor c, AbstractContainerScreen<?> w, Slot s) {
		if (window != w || words.isEmpty()) return;
		if (finds(s.getItem())) {
			c.fill(s.x - 1, s.y + 16, s.x + 17, s.y + 17, 0xFF000000 | CryoTheme.ICE & 0xffffff);
		} else c.fill(s.x, s.y, s.x + 16, s.y + 16, 0xB0080C12);
	}

	private static void forget() {
		window = null;
		field = null;
		words = "";
	}
}
