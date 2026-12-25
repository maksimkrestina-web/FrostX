package dev.nitrogenium.util.inv;

import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Clicks on slots on their way to the server, a few in every tick, like those of a quick hand: some servers throw out who sends
 * hundreds at once. Stops as soon as a slot does not hold what was expected there.
 */
final class ClickQueue {
	/** 120 in a second. */
	private static final int AT_ONCE = 6;
	/** No question about what lies there. */
	static final int ANY = -1;

	/** @param region where what hangs on the pointer may be put down if it has to stop */
	private record Click(int menu, int slot, boolean move, int expected, List<Slot> region) {
	}

	private final ArrayDeque<Click> waiting = new ArrayDeque<>();

	/** A plain click on a slot that must hold so many. */
	void click(AbstractContainerMenu menu, Slot slot, int expected, List<Slot> region) {
		waiting.add(new Click(menu.containerId, slot.index, false, expected, region));
	}

	/** Moves a stack to the other side. */
	void move(AbstractContainerMenu menu, Slot slot) {
		waiting.add(new Click(menu.containerId, slot.index, true, ANY, null));
	}

	boolean isEmpty() {
		return waiting.isEmpty();
	}

	void clear() {
		waiting.clear();
	}

	void send(Minecraft client) {
		if (waiting.isEmpty()) return;
		LocalPlayer p = client.player;
		AbstractContainerMenu menu = p == null || client.gameMode == null ? null : p.containerMenu;
		for (int n = 0; n < AT_ONCE && !waiting.isEmpty(); n++) {
			Click c = waiting.peekFirst();
			if (menu == null || menu.containerId != c.menu || c.slot >= menu.slots.size()) {
				waiting.clear(); // another window
				return;
			}
			if (c.expected != ANY && menu.getSlot(c.slot).getItem().getCount() != c.expected) {
				waiting.clear();
				putDown(client, menu, c.region);
				return;
			}
			waiting.pollFirst();
			if (c.move) Ui.quickMove(client, c.menu, c.slot);
			else Ui.click(client, c.menu, c.slot);
		}
	}

	/** Nothing is left hanging on the pointer. */
	private static void putDown(Minecraft client, AbstractContainerMenu menu, List<Slot> region) {
		if (menu.getCarried().isEmpty() || region == null) return;
		for (Slot s : region) {
			if (s.hasItem()) continue;
			Ui.click(client, menu.containerId, s.index);
			return;
		}
	}
}
