package dev.nitrogenium.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
		return client.gui.screen() == null;
	}

	/** Short message above the hotbar. */
	public static void overlay(Minecraft client, Component text) {
		if (client.gui != null) client.gui.hud.setOverlayMessage(text, false);
	}

	/** A line in the chat that only this player sees. */
	public static void chat(Minecraft client, Component text) {
		client.gui.hud.getChat().addClientSystemMessage(text);
	}

	public static int selected(Inventory inv) {
		return inv.getSelectedSlot();
	}

	public static void select(Inventory inv, int slot) {
		inv.setSelectedSlot(slot);
	}

	public static void text(GuiGraphicsExtractor c, Font font, Component text, int x, int y, int color, boolean shadow) {
		c.text(font, text, x, y, color, shadow);
	}

	public static void text(GuiGraphicsExtractor c, Font font, String text, int x, int y, int color, boolean shadow) {
		c.text(font, text, x, y, color, shadow);
	}

	public static void text(GuiGraphicsExtractor c, Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
		c.text(font, text, x, y, color, shadow);
	}

	public static void item(GuiGraphicsExtractor c, ItemStack stack, int x, int y) {
		c.item(stack, x, y);
	}

	public static void sound(Minecraft client, Holder<SoundEvent> sound, float pitch) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 0.25f));
	}

	/** Registers a key without a default binding. */
	public static KeyMapping unboundKey(String id, KeyMapping.Category category) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(id, InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
	}
}
