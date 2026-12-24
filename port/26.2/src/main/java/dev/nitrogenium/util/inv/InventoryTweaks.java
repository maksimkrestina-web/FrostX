package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.mixin.inv.HandledScreenAccessor;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Inventory sorting (a button on chests, shulker boxes and the inventory) and hotbar refill.
 * Everything is done with ordinary slot clicks, the same packets a player's own clicks send, so it
 * works on any server that allows normal inventory use; sorting and depositing send them a few per
 * tick and stop safely if the server disagrees.
 */
public final class InventoryTweaks {
	private static int prevSelected = -1;
	private static ItemStack prevStack = ItemStack.EMPTY;

	private InventoryTweaks() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register(InventoryTweaks::afterInit);
	}

	// ---------------------------------------------------------------- sort button

	private static void afterInit(Minecraft client, Screen screen, int width, int height) {
		if (!(screen instanceof AbstractContainerScreen<?> hs) || screen instanceof CreativeModeInventoryScreen) return;
		if (!NitrogeniumConfig.get().sortButton) return;
		AbstractContainerMenu handler = hs.getMenu();
		if (!sortable(handler) && playerMain(handler, client.player).isEmpty()) return;
		HandledScreenAccessor a = (HandledScreenAccessor) hs;
		int x = a.nitrogenium$x() + a.nitrogenium$backgroundWidth() - 15;
		int y = a.nitrogenium$y() + 3;
		Screens.getWidgets(screen).add(new CryoButton(x, y, 12, 12, Component.literal("\u21c5"), b -> sort(client, hs))
				.tooltip(Component.translatable("nitrogenium.inv.sort")));
		if (sortable(handler)) {
			// put everything from the inventory that the chest already holds into it
			Screens.getWidgets(screen).add(new CryoButton(x - 14, y, 12, 12, Component.literal("\u21e3"), b -> deposit(client, hs))
					.tooltip(Component.translatable("nitrogenium.inv.deposit")));
			Screens.getWidgets(screen).add(new CryoButton(x - 28, y, 12, 12, Component.literal("\u21e1"), b -> takeAll(client, hs))
					.tooltip(Component.translatable("nitrogenium.inv.take_all")));
			// the player's own inventory below the chest gets its own sort button
			List<Slot> own = playerMain(handler, client.player);
			if (!own.isEmpty()) {
				Screens.getWidgets(screen).add(new CryoButton(x, a.nitrogenium$y() + own.get(0).y - 14, 12, 12, Component.literal("\u21c5"), b -> sort(client, hs, true))
						.tooltip(Component.translatable("nitrogenium.inv.sort_own")));
			}
		}
	}

	/**
	 * Moves every stack of the main inventory (not the hotbar) whose item the container already
	 * holds into the container, like a shift-click on each (Inventory Profiles' "dump matching").
	 */
	public static void deposit(Minecraft client, AbstractContainerScreen<?> screen) {
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null) return;
		AbstractContainerMenu handler = screen.getMenu();
		if (!handler.getCarried().isEmpty() || !sortable(handler) || !QUEUE.isEmpty()) return;
		List<Slot> chest = containerSlots(handler, player);
		for (Slot s : playerMain(handler, player)) {
			ItemStack st = s.getItem();
			if (st.isEmpty()) continue;
			boolean present = false;
			for (Slot c : chest) {
				if (ItemStack.isSameItemSameComponents(c.getItem(), st)) {
					present = true;
					break;
				}
			}
			if (present) QUEUE.add(new Pending(handler.containerId, s.index, ContainerInput.QUICK_MOVE, -1, null));
		}
	}

	/** Moves everything out of the container into the inventory, like a shift-click on each stack. */
	public static void takeAll(Minecraft client, AbstractContainerScreen<?> screen) {
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null) return;
		AbstractContainerMenu handler = screen.getMenu();
		if (!handler.getCarried().isEmpty() || !sortable(handler) || !QUEUE.isEmpty()) return;
		for (Slot s : containerSlots(handler, player)) {
			if (s.hasItem()) QUEUE.add(new Pending(handler.containerId, s.index, ContainerInput.QUICK_MOVE, -1, null));
		}
	}

	/** Chests, barrels, ender chests and shulker boxes: plain storage, safe to reorder. */
	private static boolean sortable(AbstractContainerMenu handler) {
		return handler instanceof ChestMenu || handler instanceof ShulkerBoxMenu;
	}

	private static List<Slot> containerSlots(AbstractContainerMenu handler, LocalPlayer player) {
		List<Slot> out = new ArrayList<>();
		for (Slot s : handler.slots) {
			if (s.container != player.getInventory()) out.add(s);
		}
		return out;
	}

	/** The 27 main-inventory slots (not the hotbar, armour or offhand). */
	private static List<Slot> playerMain(AbstractContainerMenu handler, LocalPlayer player) {
		List<Slot> out = new ArrayList<>();
		if (player == null) return out;
		for (Slot s : handler.slots) {
			if (s.container == player.getInventory() && s.getContainerSlot() >= 9 && s.getContainerSlot() < 36) out.add(s);
		}
		return out;
	}

	/**
	 * Sorts the open container, or the player's main inventory when there is none. The whole sort is
	 * planned first ({@link SortPlanner}) and then sent {@link #CLICKS_PER_TICK} clicks per tick:
	 * servers with packet-rate checks no longer kick for a burst of a few hundred clicks in one tick.
	 */
	public static void sort(Minecraft client, AbstractContainerScreen<?> screen) {
		sort(client, screen, false);
	}

	/** {@code own}: the player's inventory even while a chest is open. */
	public static void sort(Minecraft client, AbstractContainerScreen<?> screen, boolean own) {
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null || !QUEUE.isEmpty()) return;
		AbstractContainerMenu handler = screen.getMenu();
		if (!handler.getCarried().isEmpty()) return;
		List<Slot> region = sortable(handler) && !own ? containerSlots(handler, player) : playerMain(handler, player);
		if (region.isEmpty()) return;

		// kinds: one number per distinct item + components; ranks: their sort order
		List<ItemStack> kinds = new ArrayList<>();
		kinds.add(ItemStack.EMPTY);
		int[] kind = new int[region.size()], count = new int[region.size()];
		for (int i = 0; i < region.size(); i++) {
			ItemStack st = region.get(i).getItem();
			if (st.isEmpty()) continue;
			int k = -1;
			for (int j = 1; j < kinds.size(); j++) {
				if (ItemStack.isSameItemSameComponents(kinds.get(j), st)) {
					k = j;
					break;
				}
			}
			if (k < 0) {
				kinds.add(st.copyWithCount(1));
				k = kinds.size() - 1;
			}
			kind[i] = k;
			count[i] = st.getCount();
		}
		int[] max = new int[kinds.size()], rank = new int[kinds.size()];
		Integer[] order = new Integer[kinds.size() - 1];
		for (int j = 1; j < kinds.size(); j++) {
			max[j] = Math.max(1, kinds.get(j).getMaxStackSize());
			order[j - 1] = j;
		}
		java.util.Arrays.sort(order, (a, b) -> ORDER.compare(kinds.get(a), kinds.get(b)));
		for (int r = 0; r < order.length; r++) rank[order[r]] = r;
		for (SortPlanner.Click c : new SortPlanner(kind, count, max, rank).plan()) {
			Slot slot = region.get(c.index());
			QUEUE.add(new Pending(handler.containerId, slot.index, ContainerInput.PICKUP, c.expectedCount(), region));
		}
	}

	private static final Comparator<ItemStack> ORDER = Comparator
			.<ItemStack>comparingInt(s -> BuiltInRegistries.ITEM.getId(s.getItem()))
			.thenComparing(s -> s.getHoverName().getString());

	// ---------------------------------------------------------------- throttled clicks

	/** Clicks per client tick: 6 × 20 = 120 per second, below the usual anti-cheat limits. */
	static final int CLICKS_PER_TICK = 6;

	/** A planned click; {@code expectedCount} −1 = no check (deposit). */
	private record Pending(int syncId, int slotId, ContainerInput action, int expectedCount, List<Slot> region) {
	}

	private static final java.util.ArrayDeque<Pending> QUEUE = new java.util.ArrayDeque<>();

	/** Leaving the world: nothing left to send, no stack remembered. */
	public static void reset() {
		QUEUE.clear();
		prevSelected = -1;
		prevStack = ItemStack.EMPTY;
	}

	/** True while a sort or deposit is still being sent. */
	public static boolean busy() {
		return !QUEUE.isEmpty();
	}

	/**
	 * Sends the next clicks. Stops the rest when the screen changed or a slot no longer holds what
	 * the plan expects (the server refused a click, another player took items): then whatever is on
	 * the cursor goes back into an empty slot of the same region, never left hanging.
	 */
	private static void pump(Minecraft client) {
		if (QUEUE.isEmpty()) return;
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null) {
			QUEUE.clear();
			return;
		}
		AbstractContainerMenu handler = player.containerMenu;
		for (int n = 0; n < CLICKS_PER_TICK && !QUEUE.isEmpty(); n++) {
			Pending p = QUEUE.peekFirst();
			if (handler == null || handler.containerId != p.syncId() || p.slotId() >= handler.slots.size()) {
				QUEUE.clear();
				return;
			}
			Slot slot = handler.getSlot(p.slotId());
			if (p.expectedCount() >= 0 && slot.getItem().getCount() != p.expectedCount()) {
				abort(client, handler, p.region());
				return;
			}
			QUEUE.pollFirst();
			client.gameMode.handleContainerInput(p.syncId(), p.slotId(), 0, p.action(), player);
		}
	}

	private static void abort(Minecraft client, AbstractContainerMenu handler, List<Slot> region) {
		QUEUE.clear();
		if (handler.getCarried().isEmpty() || region == null) return;
		for (Slot s : region) {
			if (!s.hasItem()) {
				client.gameMode.handleContainerInput(handler.containerId, s.index, 0, ContainerInput.PICKUP, client.player);
				return;
			}
		}
	}

	// ---------------------------------------------------------------- hotbar refill

	/**
	 * Client tick: when the last item of the selected hotbar stack was used up (block placed, food
	 * eaten, tool broken), the same item is swapped in from the inventory. Dropping a whole stack
	 * does not count: only a stack that had exactly one item left is refilled.
	 */
	public static void onTick(Minecraft client) {
		pump(client);
		LocalPlayer player = client.player;
		if (player == null || client.gameMode == null) {
			prevSelected = -1;
			prevStack = ItemStack.EMPTY;
			return;
		}
		Inventory inv = player.getInventory();
		int sel = inv.getSelectedSlot();
		ItemStack now = inv.getSelectedItem();
		if (NitrogeniumConfig.get().autoRefill && client.gui.screen() == null && sel == prevSelected
				&& now.isEmpty() && prevStack.getCount() == 1 && !prevStack.isEmpty() && player.isAlive()) {
			refill(client, player, inv, sel, prevStack);
			now = inv.getSelectedItem();
		}
		prevSelected = sel;
		prevStack = now.isEmpty() ? ItemStack.EMPTY : now.copy();
	}

	/** The held item is being thrown away on purpose: no refill for it. */
	public static void onDrop() {
		prevStack = ItemStack.EMPTY;
	}

	private static void refill(Minecraft client, LocalPlayer player, Inventory inv, int sel, ItemStack used) {
		int found = -1;
		// main inventory first, then the rest of the hotbar
		for (int i = 9; i < 36 && found < 0; i++) if (matches(inv.getItem(i), used)) found = i;
		for (int i = 0; i < 9 && found < 0; i++) if (i != sel && matches(inv.getItem(i), used)) found = i;
		if (found < 0) return;
		int slotId = found < 9 ? 36 + found : found; // PlayerScreenHandler: main 9..35, hotbar 36..44
		client.gameMode.handleContainerInput(player.inventoryMenu.containerId, slotId, sel, ContainerInput.SWAP, player);
	}

	private static boolean matches(ItemStack candidate, ItemStack used) {
		if (candidate.isEmpty()) return false;
		// tools and armour: same item, any wear; everything else must be the same exact item
		return used.isDamageableItem() ? candidate.is(used.getItem()) : ItemStack.isSameItemSameComponents(candidate, used);
	}
}
