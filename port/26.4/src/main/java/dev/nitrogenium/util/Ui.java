package dev.nitrogenium.util;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.GuiPipeline;
import dev.nitrogenium.compat.DynamicTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;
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

	public static void text(GuiGraphicsExtractor c, Font font, Component text, int x, int y, int color) {
		text(c, font, text, x, y, color, true);
	}

	public static void text(GuiGraphicsExtractor c, Font font, String text, int x, int y, int color) {
		text(c, font, text, x, y, color, true);
	}

	/** With its middle at x. */
	public static void centered(GuiGraphicsExtractor c, Font font, Component text, int x, int y, int color) {
		text(c, font, text, x - font.width(text) / 2, y, color, true);
	}

	public static void centered(GuiGraphicsExtractor c, Font font, String text, int x, int y, int color) {
		text(c, font, text, x - font.width(text) / 2, y, color, true);
	}

	public static void item(GuiGraphicsExtractor c, ItemStack stack, int x, int y) {
		c.item(stack, x, y);
	}

	/** Number and bar of wear on an item. */
	public static void itemMarks(GuiGraphicsExtractor c, Font font, ItemStack stack, int x, int y) {
		c.itemDecorations(font, stack, x, y);
	}

	/** A picture of the interface atlas in a colour. */
	public static void sprite(GuiGraphicsExtractor c, Identifier id, int x, int y, int w, int h, int color) {
		c.blitSprite(GuiPipeline.TEXTURED, id, x, y, w, h, color);
	}

	/** A whole texture of its own into a place. */
	public static void picture(GuiGraphicsExtractor c, Identifier id, int x, int y, int w, int h, int tw, int th) {
		part(c, id, x, y, 0f, 0f, w, h, tw, th, tw, th, 0xFFFFFFFF);
	}

	/** A part of a texture, from (u, v) on and pw by ph large, in a colour. */
	public static void part(GuiGraphicsExtractor c, Identifier id, int x, int y, float u, float v, int w, int h, int pw, int ph, int tw, int th, int color) {
		c.blit(GuiPipeline.TEXTURED, id, x, y, u, v, w, h, pw, ph, tw, th, color);
	}

	/** A whole texture that has been drawn into: its first row is the lowest. */
	public static void drawn(GuiGraphicsExtractor c, Identifier id, int x, int y, int w, int h) {
		c.blit(id, x, y, x + w, y + h, 0f, 1f, 1f, 0f);
	}

	/** An empty picture to paint in. */
	public static DynamicTexture texture(String name, int w, int h) {
		return new DynamicTexture(() -> "nitrogenium " + name, w, h, false);
	}

	public static DynamicTexture texture(String name, NativeImage image) {
		return new DynamicTexture(() -> "nitrogenium " + name, image);
	}

	/** One point, as 0xAARRGGBB. */
	public static void put(NativeImage image, int x, int y, int color) {
		image.setPixel(x, y, color);
	}

	public static int get(NativeImage image, int x, int y) {
		return image.getPixel(x, y);
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("nitrogenium", path);
	}

	/** The picture of an effect, 18 by 18. */
	public static Identifier effect(Holder<MobEffect> effect) {
		return Hud.getMobEffectSprite(effect);
	}

	/** The head of a player as a letter, null if this version of the game has no such letters. */
	public static Component head(GameProfile who) {
		return Component.object(new PlayerSprite(ResolvableProfile.createResolved(who), true));
	}

	public static String name(GameProfile who) {
		return who.name();
	}

	// ---- slots, as if clicked by hand

	public static void click(Minecraft client, int menu, int slot) {
		client.gameMode.handleContainerInput(menu, slot, 0, ContainerInput.PICKUP, client.player);
	}

	/** To the other side. */
	public static void quickMove(Minecraft client, int menu, int slot) {
		client.gameMode.handleContainerInput(menu, slot, 0, ContainerInput.QUICK_MOVE, client.player);
	}

	/** With a slot of the hotbar. */
	public static void swap(Minecraft client, int menu, int slot, int hotbar) {
		client.gameMode.handleContainerInput(menu, slot, hotbar, ContainerInput.SWAP, client.player);
	}

	// ---- moving and scaling what is drawn next

	public static void push(GuiGraphicsExtractor c) {
		c.pose().pushMatrix();
	}

	public static void move(GuiGraphicsExtractor c, float x, float y) {
		c.pose().translate(x, y);
	}

	public static void grow(GuiGraphicsExtractor c, float x, float y) {
		c.pose().scale(x, y);
	}

	public static void turn(GuiGraphicsExtractor c, float radians) {
		c.pose().rotate(radians);
	}

	public static void pop(GuiGraphicsExtractor c) {
		c.pose().popMatrix();
	}

	/** Name of the dimension somebody is in, such as {@code minecraft:the_nether}. */
	public static String dimension(Level level) {
		return level.dimension().identifier().toString();
	}

	/** Time of day and number of days, in ticks. */
	public static long dayTime(Level level) {
		return level.getOverworldClockTime();
	}

	public static void sound(Minecraft client, Holder<SoundEvent> sound, float pitch) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 0.25f));
	}

	/** Not one of the interface's own sounds, and quieter. */
	public static void sound(Minecraft client, SoundEvent sound, float pitch, float volume) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound), pitch, volume));
	}

	// ---- buttons and fields

	public static void show(AbstractWidget w, boolean on) {
		w.setVisible(on);
	}

	public static boolean shown(AbstractWidget w) {
		return w.isVisible();
	}

	/** Registers a key. */
	public static KeyMapping key(String id, int key, KeyMapping.Category category) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(id, InputConstants.Type.KEYBOARD, key, category));
	}

	/** Registers a key without a default binding. */
	public static KeyMapping unboundKey(String id, KeyMapping.Category category) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping(id, InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), category));
	}
}
