package dev.nitrogenium.util.hud;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.Ui;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Elytra panel, only while gliding: speed, height above the ground, dive angle, how long the wings
 * still last (they lose one point per second of flight; Unbreaking makes it last longer) and the
 * rockets left. Texts are made five times per second, not every frame.
 */
public final class FlightPanel {
	private static final int LINES = 4, H = LINES * 10 + 6;
	private static final Component[] TEXT = new Component[LINES];
	private static final int[] COLOR = new int[LINES];
	private static long built;
	private static int width;

	private FlightPanel() {
	}

	/** Seconds as m:ss. */
	static String time(int seconds) {
		return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
	}

	public static void render(GuiGraphics c, Minecraft client) {
		boolean flying = client.player.isFallFlying();
		if (!flying && !HudLayout.editing) return;
		long now = System.currentTimeMillis();
		if (now - built >= 200 || TEXT[0] == null) {
			built = now;
			build(client);
		}
		Font font = client.font;
		int defX = c.guiWidth() / 2 + 60, defY = c.guiHeight() / 2 - HudLayout.scaled(H) / 2;
		HudLayout.begin(c, HudLayout.Panel.FLIGHT, defX, defY, width, H);
		CryoTheme.glass(c, 0, 0, width, H, HudLayout.bg(0x8C0B1017), HudLayout.border(CryoTheme.BORDER));
		for (int i = 0; i < LINES; i++) Ui.text(c, font, TEXT[i], 5, 4 + i * 10, COLOR[i], true);
		HudLayout.end(c);
	}

	private static void build(Minecraft client) {
		var p = client.player;
		double dx = p.getX() - p.xo, dy = p.getY() - p.yo, dz = p.getZ() - p.zo;
		double speed = Math.sqrt(dx * dx + dy * dy + dz * dz) * 20;
		line(0, 0xFFE0F2FE, "nitrogenium.flight.speed", String.format(Locale.ROOT, "%.0f", speed));
		String fast = dev.nitrogenium.egg.Eggs.speed(speed);
		if (fast != null) {
			TEXT[0] = Component.literal(fast);
			COLOR[0] = 0xFFFFA23A;
		}
		int ground = client.level.getHeight(Heightmap.Types.MOTION_BLOCKING, p.getBlockX(), p.getBlockZ());
		int above = (int) Math.floor(p.getY()) - ground;
		// heading down with less than two seconds to the ground
		boolean low = dy < -0.2 && above >= 0 && above < -dy * 40;
		line(1, low ? 0xFFFF5A5A : 0xFFE0F2FE, "nitrogenium.flight.height", Integer.toString(above));
		line(2, 0xFFE0F2FE, "nitrogenium.flight.angle", String.format(Locale.ROOT, "%+.0f\u00b0", -p.getXRot()));
		ItemStack wings = p.getItemBySlot(EquipmentSlot.CHEST);
		int left = wings.isDamageableItem() ? Math.max(0, wings.getMaxDamage() - wings.getDamageValue() - 1) : 0;
		Inventory inv = p.getInventory();
		int rockets = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (s.is(Items.FIREWORK_ROCKET)) rockets += s.getCount();
		}
		TEXT[3] = Component.translatable("nitrogenium.flight.wings", time(left), rockets);
		// grows with the longest line, never shrinks and jitters while numbers change
		for (Component t : TEXT) width = Math.max(width, client.font.width(t) + 10);
		COLOR[3] = left < 30 ? 0xFFFF5A5A : left < 90 ? 0xFFF2C14E : 0xFF7CE38B;
	}

	private static void line(int i, int color, String key, String value) {
		TEXT[i] = Component.translatable(key, value);
		COLOR[i] = color;
	}

	public static void reset() {
		TEXT[0] = null;
		width = 0;
	}
}
