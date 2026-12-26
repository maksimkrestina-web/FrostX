package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Card;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PlayerRideableJumping;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Collections;
import java.util.Locale;

/**
 * What one looks at: its name and picture, how far a crop has grown, whether the tool in the hand is the right one, how far one has
 * dug; the health of a creature and what a horse can do. Only what the game shows anybody who looks closely.
 */
public final class LookPanel {
	private static final int GREEN = 0xFF6EDC9A, RED = 0xFFFF6B78, WARM = 0xFFF7C35F;
	private static final Card CARD = new Card(HudLayout.Panel.LOOK_AT);
	private static final Object NOTHING = new Object();
	/** What the lines were made for. A creature is known by its number: an object would keep its whole world alive. */
	private static Object known = NOTHING;
	private static int number, details;
	private static float health, whole;
	private static long gone;

	private LookPanel() {
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		boolean on = NitrogeniumConfig.get().lookAtHud && look(client);
		long now = System.currentTimeMillis();
		if (on) gone = now;
		// between two blocks one looks past for a moment
		if (!CARD.step(on || now - gone < 180 && !CARD.isEmpty())) return;
		int w = HudLayout.scaled(CARD.width()), x = (c.guiWidth() - w) / 2;
		int below = Math.max(HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, x, x + w), HudLayout.bottomOfTopPanel(HudLayout.Panel.COMPASS, x, x + w));
		CARD.draw(c, client.font, x, below > 0 ? below + 9 : 4);
	}

	private static boolean look(Minecraft client) {
		HitResult hit = client.hitResult;
		if (hit instanceof BlockHitResult b && hit.getType() != HitResult.Type.MISS) {
			BlockState s = client.level.getBlockState(b.getBlockPos());
			if (s.isAir()) return false;
			// 0: any will do; 1: the held one gets what falls out; 2: it does not
			int tool = !s.requiresCorrectToolForDrops() || client.player.getAbilities().instabuild ? 0 : client.player.hasCorrectToolForDrops(s) ? 1 : 2;
			int dug = client.gameMode == null ? -1 : client.gameMode.getDestroyStage(), d = tool | dug + 1 << 2;
			if (known != s || details != d) {
				known = s;
				details = d;
				block(s, tool, dug);
				CARD.done(client.font);
			}
			return true;
		}
		if (hit instanceof EntityHitResult e) {
			Entity it = e.getEntity();
			float h = it instanceof LivingEntity l ? l.getHealth() : 0f, m = it instanceof LivingEntity l ? l.getMaxHealth() : 0f;
			if (known != CARD || number != it.getId() || h != health || m != whole) {
				known = CARD;
				number = it.getId();
				health = h;
				whole = m;
				creature(it);
				CARD.done(client.font);
			}
			return true;
		}
		if (!HudLayout.editing) return false;
		if (known != NOTHING || CARD.isEmpty()) {
			known = NOTHING;
			CARD.clear().line(Glyph.EYE, CryoTheme.ICE, Component.translatable("nitrogenium.editor.sample_look_at")).done(client.font);
		}
		return true;
	}

	// ---------------------------------------------------------------- blocks

	private static void block(BlockState s, int tool, int dug) {
		Block b = s.getBlock();
		ItemStack icon = new ItemStack(b.asItem());
		CARD.clear().line(null, 0, b.getName());
		if (!icon.isEmpty()) CARD.item(icon);
		if (dug >= 0) CARD.bar((dug + 1) / 10f, 0xFF000000 | CryoTheme.ICE);
		for (Property<?> p : s.getProperties()) {
			if (p instanceof IntegerProperty n) number(s, n, BuiltInRegistries.BLOCK.getKey(b).getPath());
		}
		if (tool > 0) CARD.line(tool == 1 ? Glyph.CHECK : Glyph.CROSS, tool == 1 ? GREEN : RED, Component.translatable(tool == 1 ? "nitrogenium.look.tool_ok" : "nitrogenium.look.tool_wrong"));
		mod(BuiltInRegistries.BLOCK.getKey(b).getNamespace());
	}

	/** Blocks of other mods say where they come from. */
	private static void mod(String space) {
		if (space.equals("minecraft")) return;
		String name = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(space).map(m -> m.getMetadata().getName()).orElse(space);
		CARD.line(null, 0, Component.literal(name).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
	}

	private static void number(BlockState s, IntegerProperty p, String block) {
		int v = s.getValue(p), most = Collections.max(p.getPossibleValues());
		switch (p.getName()) {
			case "age" -> {
				// cactus, fire, vines count something else with it
				if (block.contains("fire") || block.contains("cactus") || block.contains("sugar_cane") || block.contains("kelp") || block.contains("vines") || block.contains("frosted") || block.contains("chorus")) return;
				boolean ripe = v == most;
				CARD.line(Glyph.LEAF, ripe ? GREEN : WARM, ripe ? Component.translatable("nitrogenium.look.ripe") : Component.translatable("nitrogenium.look.growth", v * 100 / most)).bar((float) v / most, ripe ? GREEN : WARM);
			}
			case "honey_level" -> CARD.line(Glyph.STAR, v == most ? WARM : 0xFF8FB4D0, Component.translatable("nitrogenium.look.honey", v, most)).bar((float) v / most, WARM);
			case "power" -> CARD.line(Glyph.BOLT, v > 0 ? RED : 0xFF8FB4D0, Component.translatable("nitrogenium.look.power", v)).bar(v / 15f, RED);
			case "delay" -> CARD.line(Glyph.CLOCK, RED, Component.translatable("nitrogenium.look.delay", v));
			case "note" -> CARD.line(Glyph.BOLT, 0xFFC7A6FF, Component.translatable("nitrogenium.look.note", v));
			case "moisture" -> CARD.line(Glyph.AIR, v > 0 ? 0xFF6BB8FF : WARM, Component.translatable(v > 0 ? "nitrogenium.look.wet" : "nitrogenium.look.dry"));
			case "charges" -> CARD.line(Glyph.BOLT, 0xFFC7A6FF, Component.translatable("nitrogenium.look.charges", v, most)).bar((float) v / most, 0xFFC7A6FF);
			case "bites" -> CARD.line(Glyph.FOOD, WARM, Component.translatable("nitrogenium.look.pieces", most + 1 - v));
			case "level" -> {
				if (block.equals("composter")) CARD.line(Glyph.LEAF, v == most ? GREEN : WARM, Component.translatable("nitrogenium.look.growth", v * 100 / most)).bar((float) v / most, GREEN);
				else if (block.contains("cauldron")) CARD.line(Glyph.AIR, 0xFF6BB8FF, Component.translatable("nitrogenium.look.level", v, most)).bar((float) v / most, 0xFF6BB8FF);
			}
			default -> {
			}
		}
	}

	// ---------------------------------------------------------------- creatures and things

	private static void creature(Entity e) {
		CARD.clear();
		if (e instanceof ItemEntity i) {
			ItemStack s = i.getItem();
			CARD.line(null, 0, s.getHoverName()).item(s);
			if (s.getCount() > 1) CARD.value(Component.literal("\u00d7" + s.getCount()).withStyle(ChatFormatting.GRAY));
			return;
		}
		if (e instanceof ItemFrame f && !f.getItem().isEmpty()) {
			CARD.line(null, 0, f.getItem().getHoverName()).item(f.getItem());
			return;
		}
		CARD.line(null, 0, e.getDisplayName());
		if (e instanceof LivingEntity l) {
			float part = health / Math.max(1f, whole);
			CARD.line(Glyph.HEART, RED, Component.literal(String.format(Locale.ROOT, health == Math.rint(health) ? "%.0f / %.0f" : "%.1f / %.0f", health, whole)));
			int armour = l.getArmorValue();
			if (armour > 0) CARD.value(Component.translatable("nitrogenium.look.armour", armour).withStyle(ChatFormatting.GRAY));
			CARD.bar(part, part > 0.5f ? GREEN : part > 0.25f ? WARM : RED);
			// whether a horse is worth the saddle
			if (l instanceof PlayerRideableJumping) {
				double v = l.getAttributeValue(Attributes.MOVEMENT_SPEED) * 42.16, j = l.getAttributeValue(Attributes.JUMP_STRENGTH);
				double up = -0.1817584952 * j * j * j + 3.689713992 * j * j + 2.128599134 * j - 0.343930367;
				CARD.line(Glyph.SPEED, CryoTheme.ICE, Component.translatable("nitrogenium.info.speed", String.format(Locale.ROOT, "%.1f", v)));
				CARD.line(Glyph.UP, CryoTheme.ICE, Component.translatable("nitrogenium.look.jump", String.format(Locale.ROOT, "%.1f", Math.max(0, up))));
			}
		}
		mod(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace());
	}

	public static void reset() {
		CARD.forget();
		known = NOTHING;
	}
}
