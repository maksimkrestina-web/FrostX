package dev.nitrogenium.util;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.compat.Gfx;
import dev.nitrogenium.compat.Gfx;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * The few game calls of the utilities that are named differently in every Minecraft version. The
 * utilities themselves go through here, so their code is the same on every branch.
 */
public final class Ui {
	private Ui() {
	}

	/** True when no screen is open. */
	public static boolean noScreen(Minecraft client) {
		return client.screen == null;
	}

	/** Short message above the hotbar. */
	public static void overlay(Minecraft client, Component text) {
		if (client.gui != null) client.gui.setOverlayMessage(text, false);
	}

	/** A line in the chat that only this player sees. */
	public static void chat(Minecraft client, Component text) {
		client.gui.getChat().addMessage(text);
	}

	public static int selected(Inventory inv) {
		return inv.selected;
	}

	public static void select(Inventory inv, int slot) {
		inv.selected = slot;
	}

	public static void text(GuiGraphics c, Font font, Component text, int x, int y, int color, boolean shadow) {
		Gfx.text(c, font, text, x, y, color, shadow);
	}

	public static void text(GuiGraphics c, Font font, String text, int x, int y, int color, boolean shadow) {
		Gfx.text(c, font, text, x, y, color, shadow);
	}

	public static void text(GuiGraphics c, Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
		Gfx.text(c, font, text, x, y, color, shadow);
	}

	public static void item(GuiGraphics c, ItemStack stack, int x, int y) {
		c.renderItem(stack, x, y);
	}

	public static void sound(Minecraft client, Holder<SoundEvent> sound, float pitch) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch));
	}

	/** Registers a key without a default binding. */
	public static KeyMapping unboundKey(String id, String category) {
		return KeyBindingHelper.registerKeyBinding(new KeyMapping(id, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
	}
}
