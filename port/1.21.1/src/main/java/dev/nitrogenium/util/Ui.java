package dev.nitrogenium.util;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.math.Axis;
import dev.nitrogenium.compat.Gfx;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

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

	public static void text(GuiGraphics c, Font font, Component text, int x, int y, int color) {
		text(c, font, text, x, y, color, true);
	}

	public static void text(GuiGraphics c, Font font, String text, int x, int y, int color) {
		text(c, font, text, x, y, color, true);
	}

	/** With its middle at x. */
	public static void centered(GuiGraphics c, Font font, Component text, int x, int y, int color) {
		text(c, font, text, x - font.width(text) / 2, y, color, true);
	}

	public static void centered(GuiGraphics c, Font font, String text, int x, int y, int color) {
		text(c, font, text, x - font.width(text) / 2, y, color, true);
	}

	public static void item(GuiGraphics c, ItemStack stack, int x, int y) {
		c.renderItem(stack, x, y);
	}

	/** Number and bar of wear on an item. */
	public static void itemMarks(GuiGraphics c, Font font, ItemStack stack, int x, int y) {
		c.renderItemDecorations(font, stack, x, y);
	}

	/** A picture of the interface atlas in a colour. */
	public static void sprite(GuiGraphics c, ResourceLocation id, int x, int y, int w, int h, int color) {
		if (id.getPath().endsWith(".png")) picture(c, id, x, y, w, h, w, h);
		else Gfx.sprite(c, id, x, y, w, h, color);
	}

	/** A whole texture of its own into a place. */
	public static void picture(GuiGraphics c, ResourceLocation id, int x, int y, int w, int h, int tw, int th) {
		part(c, id, x, y, 0f, 0f, w, h, tw, th, tw, th, 0xFFFFFFFF);
	}

	/** A part of a texture, from (u, v) on and pw by ph large, in a colour. */
	public static void part(GuiGraphics c, ResourceLocation id, int x, int y, float u, float v, int w, int h, int pw, int ph, int tw, int th, int color) {
		if (color == 0xFFFFFFFF) Gfx.blit(c, id, x, y, u, v, w, h, pw, ph, tw, th);
		else Gfx.blit(c, id, x, y, u, v, w, h, pw, ph, tw, th, color);
	}

	/** A whole texture that has been drawn into: its first row is the lowest. */
	public static void drawn(GuiGraphics c, ResourceLocation id, int x, int y, int w, int h) {
		Gfx.drawn(c, id, x, y, w, h);
	}

	/** An empty picture to paint in. */
	public static DynamicTexture texture(String name, int w, int h) {
		return new DynamicTexture(w, h, false);
	}

	public static DynamicTexture texture(String name, NativeImage image) {
		return new DynamicTexture(image);
	}

	/** One point, as 0xAARRGGBB. */
	public static void put(NativeImage image, int x, int y, int color) {
		image.setPixelRGBA(x, y, turned(color));
	}

	public static int get(NativeImage image, int x, int y) {
		return turned(image.getPixelRGBA(x, y));
	}

	/** Red and blue change places: pictures keep their points as ABGR in this version. */
	private static int turned(int color) {
		return color & 0xFF00FF00 | (color & 0xFF) << 16 | color >> 16 & 0xFF;
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath("nitrogenium", path);
	}

	/** The picture of an effect, 18 by 18; here a file of its own, not a part of the interface atlas. */
	public static ResourceLocation effect(Holder<MobEffect> effect) {
		return Minecraft.getInstance().getMobEffectTextures().get(effect).contents().name().withPath(p -> "textures/mob_effect/" + p + ".png");
	}

	/** The head of a player as a letter, null if this version of the game has no such letters. */
	public static Component head(GameProfile who) {
		return null; // since 1.21.9
	}

	public static String name(GameProfile who) {
		return who.getName();
	}

	// ---- slots, as if clicked by hand

	public static void click(Minecraft client, int menu, int slot) {
		client.gameMode.handleInventoryMouseClick(menu, slot, 0, ClickType.PICKUP, client.player);
	}

	/** To the other side. */
	public static void quickMove(Minecraft client, int menu, int slot) {
		client.gameMode.handleInventoryMouseClick(menu, slot, 0, ClickType.QUICK_MOVE, client.player);
	}

	/** With a slot of the hotbar. */
	public static void swap(Minecraft client, int menu, int slot, int hotbar) {
		client.gameMode.handleInventoryMouseClick(menu, slot, hotbar, ClickType.SWAP, client.player);
	}

	// ---- moving and scaling what is drawn next

	public static void push(GuiGraphics c) {
		c.pose().pushPose();
	}

	public static void move(GuiGraphics c, float x, float y) {
		c.pose().translate(x, y, 0f);
	}

	public static void grow(GuiGraphics c, float x, float y) {
		c.pose().scale(x, y, 1f);
	}

	public static void turn(GuiGraphics c, float radians) {
		c.pose().mulPose(Axis.ZP.rotation(radians));
	}

	public static void pop(GuiGraphics c) {
		c.pose().popPose();
	}

	/** Name of the dimension somebody is in, such as {@code minecraft:the_nether}. */
	public static String dimension(Level level) {
		return level.dimension().location().toString();
	}

	/** Time of day and number of days, in ticks. */
	public static long dayTime(Level level) {
		return level.getDayTime();
	}

	public static void sound(Minecraft client, Holder<SoundEvent> sound, float pitch) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch));
	}

	/** Not one of the interface's own sounds, and quieter. */
	public static void sound(Minecraft client, SoundEvent sound, float pitch, float volume) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
	}

	// ---- buttons and fields

	public static void show(AbstractWidget w, boolean on) {
		w.visible = on;
	}

	public static boolean shown(AbstractWidget w) {
		return w.visible;
	}

	/** Registers a key. */
	public static KeyMapping key(String id, int key, String category) {
		return KeyBindingHelper.registerKeyBinding(new KeyMapping(id, InputConstants.Type.KEYSYM, key, category));
	}

	/** Registers a key without a default binding. */
	public static KeyMapping unboundKey(String id, String category) {
		return KeyBindingHelper.registerKeyBinding(new KeyMapping(id, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
	}
}
