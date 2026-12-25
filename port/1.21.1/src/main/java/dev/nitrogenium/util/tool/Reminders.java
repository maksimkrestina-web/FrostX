package dev.nitrogenium.util.tool;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Where one died, until one has been there again, and a word when something one wears or holds is about to break. */
public final class Reminders {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	// by kind and stage, never by the stack: the server sends a new one after every use
	private static final Item[] KIND = new Item[SLOTS.length];
	private static final int[] STAGE = new int[SLOTS.length];
	private static final long[] SAID = new long[SLOTS.length];
	private static boolean dead;
	private static int alive;

	private Reminders() {
	}

	/** 0: fine; 1: little is left; 2: about to break. */
	static int stage(int left, int most) {
		return left <= Math.max(2, most / 100) ? 2 : left <= Math.max(5, most / 20) ? 1 : 0;
	}

	public static void onTick(Minecraft client) {
		LocalPlayer p = client.player;
		if (p == null || client.level == null) {
			dead = false;
			return;
		}
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean was = dead;
		dead = p.isDeadOrDying();
		alive = dead ? 0 : alive + 1;
		if (dead && !was && cfg.deathCoordinates) died(client, cfg, p.blockPosition());
		if (alive > 40 && cfg.lastDeathDimension != null && p.distanceToSqr(cfg.lastDeathX + 0.5, cfg.lastDeathY, cfg.lastDeathZ + 0.5) < 16 && cfg.lastDeathDimension.equals(Ui.dimension(client.level))) {
			cfg.lastDeathDimension = null; // found
			NitrogeniumConfig.save();
		}
		if (cfg.durabilityWarning && !dead) for (int i = 0; i < SLOTS.length; i++) wear(client, i, p.getItemBySlot(SLOTS[i]));
	}

	private static void died(Minecraft client, NitrogeniumConfig cfg, BlockPos at) {
		String where = Ui.dimension(client.level), place = at.getX() + " " + at.getY() + " " + at.getZ();
		cfg.lastDeathX = at.getX();
		cfg.lastDeathY = at.getY();
		cfg.lastDeathZ = at.getZ();
		cfg.lastDeathDimension = where;
		NitrogeniumConfig.save();
		Component link = Component.literal(place).withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, place))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("chat.copy.click"))));
		Ui.chat(client, Component.translatable("nitrogenium.death.message", link, Component.translatableWithFallback("nitrogenium.dimension." + where.substring(where.indexOf(':') + 1).replace('/', '.'), where))
				.withStyle(ChatFormatting.GRAY));
	}

	private static void wear(Minecraft client, int i, ItemStack s) {
		if (!s.isDamageableItem()) {
			KIND[i] = null;
			STAGE[i] = 0;
			return;
		}
		if (KIND[i] != s.getItem()) {
			KIND[i] = s.getItem();
			STAGE[i] = 0;
		}
		int left = s.getMaxDamage() - s.getDamageValue(), stage = stage(left, s.getMaxDamage());
		long now = System.currentTimeMillis();
		// going through the hotbar past a worn tool is told once in a while, "about to break" always
		if (stage > STAGE[i] && (stage == 2 || now - SAID[i] > 30_000)) {
			SAID[i] = now;
			Ui.overlay(client, Component.translatable("nitrogenium.durability.warning", s.getHoverName(), left).withStyle(stage == 2 ? ChatFormatting.RED : ChatFormatting.GOLD));
			if (stage == 2) Ui.sound(client, SoundEvents.NOTE_BLOCK_BASS, 0.7f);
		}
		STAGE[i] = stage;
	}
}
