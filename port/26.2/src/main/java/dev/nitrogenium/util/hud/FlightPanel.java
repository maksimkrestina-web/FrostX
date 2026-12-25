package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Card;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Locale;

/** Only while gliding: speed, height above the ground, where the nose points, how long the wings last and how many rockets are left. */
public final class FlightPanel {
	private static final int GREEN = 0xFF6EDC9A, RED = 0xFFFF6B78, WARM = 0xFFF7C35F;
	private static final Card CARD = new Card(HudLayout.Panel.FLIGHT);
	private static long looked;
	private static double fast;

	private FlightPanel() {
	}

	/** Seconds as m:ss. */
	static String time(int seconds) {
		return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		boolean on = NitrogeniumConfig.get().flightHud && (client.player.isFallFlying() || HudLayout.editing);
		long now = System.currentTimeMillis();
		if (on && now - looked >= 100) {
			looked = now;
			fill(client, client.player);
			CARD.done(client.font);
		}
		if (!CARD.step(on)) {
			fast = 0;
			return;
		}
		CARD.draw(c, client.font, c.guiWidth() / 2 + 60, (c.guiHeight() - HudLayout.scaled(CARD.height())) / 2);
	}

	private static void fill(Minecraft client, LocalPlayer p) {
		double dx = p.getX() - p.xo, dy = p.getY() - p.yo, dz = p.getZ() - p.zo, speed = Math.sqrt(dx * dx + dy * dy + dz * dz) * 20;
		fast = Math.max(fast * 0.999, Math.max(30, speed));
		String egg = dev.nitrogenium.egg.Eggs.speed(speed);
		CARD.clear().line(Glyph.SPEED, egg != null ? 0xFFFFA23A : CryoTheme.ICE, egg != null ? Component.literal(egg) : Component.translatable("nitrogenium.flight.speed", String.format(Locale.ROOT, "%.0f", speed)))
				.bar((float) (speed / fast), egg != null ? 0xFFFFA23A : 0xFF000000 | CryoTheme.ICE);
		int above = (int) Math.floor(p.getY()) - client.level.getHeight(Heightmap.Types.MOTION_BLOCKING, p.getBlockX(), p.getBlockZ());
		// on its way down, with less than two seconds to the ground
		boolean low = dy < -0.2 && above >= 0 && above < -dy * 40;
		CARD.line(low ? Glyph.WARN : Glyph.PIN, low ? RED : CryoTheme.ICE, Component.translatable("nitrogenium.flight.height", above).withStyle(low ? ChatFormatting.RED : ChatFormatting.WHITE));
		float nose = -p.getXRot();
		CARD.line(nose >= 0 ? Glyph.UP : Glyph.DOWN, CryoTheme.ICE, Component.translatable("nitrogenium.flight.angle", String.format(Locale.ROOT, "%+.0f\u00b0", nose)));
		ItemStack wings = p.getItemBySlot(EquipmentSlot.CHEST);
		int most = Math.max(1, wings.getMaxDamage() - 1), left = wings.isDamageableItem() ? Math.max(0, most - wings.getDamageValue()) : 0, color = left < 30 ? RED : left < 90 ? WARM : GREEN;
		// they lose a point each second, with Unbreaking they last longer
		CARD.line(Glyph.WINGS, color, Component.literal(time(left))).bar((float) left / most, color);
		Inventory inv = p.getInventory();
		int rockets = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) if (inv.getItem(i).is(Items.FIREWORK_ROCKET)) rockets += inv.getItem(i).getCount();
		CARD.line(Glyph.ROCKET, rockets == 0 ? RED : WARM, Component.literal(rockets + ""));
	}

	public static void reset() {
		CARD.forget();
		fast = 0;
	}
}
