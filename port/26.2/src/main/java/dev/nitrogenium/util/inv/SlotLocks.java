package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * Slots of one's own inventory that stay as they are: sorting, putting away and dropping leave them alone. Locked with the button in
 * the window (then touching slots locks and unlocks them), so it works without a keyboard.
 */
public final class SlotLocks {
	/** The window is waiting for slots to be touched. */
	private static boolean choosing;

	private SlotLocks() {
	}

	public static boolean locked(int slot) {
		return slot >= 0 && slot < 41 && (NitrogeniumConfig.get().lockedSlots >>> slot & 1L) != 0;
	}

	static boolean locked(Slot s) {
		return s.container instanceof Inventory && locked(s.getContainerSlot());
	}

	static boolean choosing() {
		return choosing;
	}

	static void choose(boolean on) {
		choosing = on;
	}

	/** A slot has been touched; true if this was meant for the lock. */
	public static boolean touched(Minecraft client, Slot s) {
		if (!choosing || s == null || !(s.container instanceof Inventory) || s.getContainerSlot() >= 41) return false;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		cfg.lockedSlots ^= 1L << s.getContainerSlot();
		NitrogeniumConfig.save();
		Ui.sound(client, SoundEvents.UI_BUTTON_CLICK, locked(s) ? 1.4f : 0.9f);
		return true;
	}

	/** Over a slot, after its item. */
	public static void draw(GuiGraphicsExtractor c, Slot s) {
		if (!(s.container instanceof Inventory)) return;
		boolean locked = locked(s);
		if (!locked && !choosing) return;
		if (locked) {
			c.fill(s.x, s.y, s.x + 16, s.y + 1, 0xA0000000 | CryoTheme.ICE & 0xffffff);
			c.fill(s.x, s.y + 1, s.x + 1, s.y + 16, 0xA0000000 | CryoTheme.ICE & 0xffffff);
			Ui.push(c);
			Ui.move(c, s.x - 1f, s.y - 1f);
			Ui.grow(c, 0.78f, 0.78f);
			Glyph.LOCK.draw(c, 1, 1, 0xE0000000);
			Glyph.LOCK.draw(c, 0, 0, choosing ? 0xFFFFFFFF : CryoTheme.ICE);
			Ui.pop(c);
		} else c.fill(s.x, s.y, s.x + 16, s.y + 16, 0x3038BDF8);
	}
}
