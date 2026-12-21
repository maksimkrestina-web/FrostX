package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.mixin.inv.HandledScreenAccessor;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;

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

	private static void afterInit(MinecraftClient client, Screen screen, int width, int height) {
		if (!(screen instanceof HandledScreen<?> hs) || screen instanceof CreativeInventoryScreen) return;
		if (!NitrogeniumConfig.get().sortButton) return;
		ScreenHandler handler = hs.getScreenHandler();
		if (!sortable(handler) && playerMain(handler, client.player).isEmpty()) return;
		HandledScreenAccessor a = (HandledScreenAccessor) hs;
		int x = a.nitrogenium$x() + a.nitrogenium$backgroundWidth() - 15;
		int y = a.nitrogenium$y() + 3;
		Screens.getButtons(screen).add(new CryoButton(x, y, 12, 12, Text.literal("\u21c5"), b -> sort(client, hs))
				.tooltip(Text.translatable("nitrogenium.inv.sort")));
		if (sortable(handler)) {
			// put everything from the inventory that the chest already holds into it
			Screens.getButtons(screen).add(new CryoButton(x - 14, y, 12, 12, Text.literal("\u21e3"), b -> deposit(client, hs))
					.tooltip(Text.translatable("nitrogenium.inv.deposit")));
		}
	}

	/**
	 * Moves every stack of the main inventory (not the hotbar) whose item the container already
	 * holds into the container, like a shift-click on each (Inventory Profiles' "dump matching").
	 */
	public static void deposit(MinecraftClient client, HandledScreen<?> screen) {
		ClientPlayerEntity player = client.player;
		if (player == null || client.interactionManager == null) return;
		ScreenHandler handler = screen.getScreenHandler();
		if (!handler.getCursorStack().isEmpty() || !sortable(handler) || !QUEUE.isEmpty()) return;
		List<Slot> chest = containerSlots(handler, player);
		for (Slot s : playerMain(handler, player)) {
			ItemStack st = s.getStack();
			if (st.isEmpty()) continue;
			boolean present = false;
			for (Slot c : chest) {
				if (ItemStack.areItemsAndComponentsEqual(c.getStack(), st)) {
					present = true;
					break;
				}
			}
			if (present) QUEUE.add(new Pending(handler.syncId, s.id, SlotActionType.QUICK_MOVE, -1, null));
		}
	}

	/** Chests, barrels, ender chests and shulker boxes: plain storage, safe to reorder. */
	private static boolean sortable(ScreenHandler handler) {
		return handler instanceof GenericContainerScreenHandler || handler instanceof ShulkerBoxScreenHandler;
	}

	private static List<Slot> containerSlots(ScreenHandler handler, ClientPlayerEntity player) {
		List<Slot> out = new ArrayList<>();
		for (Slot s : handler.slots) {
			if (s.inventory != player.getInventory()) out.add(s);
		}
		return out;
	}

	/** The 27 main-inventory slots (not the hotbar, armour or offhand). */
	private static List<Slot> playerMain(ScreenHandler handler, ClientPlayerEntity player) {
		List<Slot> out = new ArrayList<>();
		if (player == null) return out;
		for (Slot s : handler.slots) {
			if (s.inventory == player.getInventory() && s.getIndex() >= 9 && s.getIndex() < 36) out.add(s);
		}
		return out;
	}

	/**
	 * Sorts the open container, or the player's main inventory when there is none. The whole sort is
	 * planned first ({@link SortPlanner}) and then sent {@link #CLICKS_PER_TICK} clicks per tick:
	 * servers with packet-rate checks no longer kick for a burst of a few hundred clicks in one tick.
	 */
	public static void sort(MinecraftClient client, HandledScreen<?> screen) {
		ClientPlayerEntity player = client.player;
		if (player == null || client.interactionManager == null || !QUEUE.isEmpty()) return;
		ScreenHandler handler = screen.getScreenHandler();
		if (!handler.getCursorStack().isEmpty()) return;
		List<Slot> region = sortable(handler) ? containerSlots(handler, player) : playerMain(handler, player);
		if (region.isEmpty()) return;

		// kinds: one number per distinct item + components; ranks: their sort order
		List<ItemStack> kinds = new ArrayList<>();
		kinds.add(ItemStack.EMPTY);
		int[] kind = new int[region.size()], count = new int[region.size()];
		for (int i = 0; i < region.size(); i++) {
			ItemStack st = region.get(i).getStack();
			if (st.isEmpty()) continue;
			int k = -1;
			for (int j = 1; j < kinds.size(); j++) {
				if (ItemStack.areItemsAndComponentsEqual(kinds.get(j), st)) {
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
			max[j] = Math.max(1, kinds.get(j).getMaxCount());
			order[j - 1] = j;
		}
		java.util.Arrays.sort(order, (a, b) -> ORDER.compare(kinds.get(a), kinds.get(b)));
		for (int r = 0; r < order.length; r++) rank[order[r]] = r;
		for (SortPlanner.Click c : new SortPlanner(kind, count, max, rank).plan()) {
			Slot slot = region.get(c.index());
			QUEUE.add(new Pending(handler.syncId, slot.id, SlotActionType.PICKUP, c.expectedCount(), region));
		}
	}

	private static final Comparator<ItemStack> ORDER = Comparator
			.<ItemStack>comparingInt(s -> Registries.ITEM.getRawId(s.getItem()))
			.thenComparing(s -> s.getName().getString());

	// ---------------------------------------------------------------- throttled clicks

	/** Clicks per client tick: 6 × 20 = 120 per second, below the usual anti-cheat limits. */
	static final int CLICKS_PER_TICK = 6;

	/** A planned click; {@code expectedCount} −1 = no check (deposit). */
	private record Pending(int syncId, int slotId, SlotActionType action, int expectedCount, List<Slot> region) {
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
	private static void pump(MinecraftClient client) {
		if (QUEUE.isEmpty()) return;
		ClientPlayerEntity player = client.player;
		if (player == null || client.interactionManager == null) {
			QUEUE.clear();
			return;
		}
		ScreenHandler handler = player.currentScreenHandler;
		for (int n = 0; n < CLICKS_PER_TICK && !QUEUE.isEmpty(); n++) {
			Pending p = QUEUE.peekFirst();
			if (handler == null || handler.syncId != p.syncId() || p.slotId() >= handler.slots.size()) {
				QUEUE.clear();
				return;
			}
			Slot slot = handler.getSlot(p.slotId());
			if (p.expectedCount() >= 0 && slot.getStack().getCount() != p.expectedCount()) {
				abort(client, handler, p.region());
				return;
			}
			QUEUE.pollFirst();
			client.interactionManager.clickSlot(p.syncId(), p.slotId(), 0, p.action(), player);
		}
	}

	private static void abort(MinecraftClient client, ScreenHandler handler, List<Slot> region) {
		QUEUE.clear();
		if (handler.getCursorStack().isEmpty() || region == null) return;
		for (Slot s : region) {
			if (!s.hasStack()) {
				client.interactionManager.clickSlot(handler.syncId, s.id, 0, SlotActionType.PICKUP, client.player);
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
	public static void onTick(MinecraftClient client) {
		pump(client);
		ClientPlayerEntity player = client.player;
		if (player == null || client.interactionManager == null) {
			prevSelected = -1;
			prevStack = ItemStack.EMPTY;
			return;
		}
		PlayerInventory inv = player.getInventory();
		int sel = inv.getSelectedSlot();
		ItemStack now = inv.getSelectedStack();
		if (NitrogeniumConfig.get().autoRefill && client.currentScreen == null && sel == prevSelected
				&& now.isEmpty() && prevStack.getCount() == 1 && !prevStack.isEmpty() && player.isAlive()) {
			refill(client, player, inv, sel, prevStack);
			now = inv.getSelectedStack();
		}
		prevSelected = sel;
		prevStack = now.isEmpty() ? ItemStack.EMPTY : now.copy();
	}

	private static void refill(MinecraftClient client, ClientPlayerEntity player, PlayerInventory inv, int sel, ItemStack used) {
		int found = -1;
		// main inventory first, then the rest of the hotbar
		for (int i = 9; i < 36 && found < 0; i++) if (matches(inv.getStack(i), used)) found = i;
		for (int i = 0; i < 9 && found < 0; i++) if (i != sel && matches(inv.getStack(i), used)) found = i;
		if (found < 0) return;
		int slotId = found < 9 ? 36 + found : found; // PlayerScreenHandler: main 9..35, hotbar 36..44
		client.interactionManager.clickSlot(player.playerScreenHandler.syncId, slotId, sel, SlotActionType.SWAP, player);
	}

	private static boolean matches(ItemStack candidate, ItemStack used) {
		if (candidate.isEmpty()) return false;
		// tools and armour: same item, any wear; everything else must be the same exact item
		return used.isDamageable() ? candidate.isOf(used.getItem()) : ItemStack.areItemsAndComponentsEqual(candidate, used);
	}
}
