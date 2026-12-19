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
 * works on any server that allows normal inventory use.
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
		if (!handler.getCursorStack().isEmpty() || !sortable(handler)) return;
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
			if (present) client.interactionManager.clickSlot(handler.syncId, s.id, 0, SlotActionType.QUICK_MOVE, player);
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

	private static final Comparator<ItemStack> ORDER = Comparator
			.<ItemStack>comparingInt(s -> Registries.ITEM.getRawId(s.getItem()))
			.thenComparing(s -> -s.getCount())
			.thenComparing(s -> s.getName().getString());

	/** Sorts the open container, or the player's main inventory when there is none. */
	public static void sort(MinecraftClient client, HandledScreen<?> screen) {
		ClientPlayerEntity player = client.player;
		if (player == null || client.interactionManager == null) return;
		ScreenHandler handler = screen.getScreenHandler();
		if (!handler.getCursorStack().isEmpty()) return;
		List<Slot> region = sortable(handler) ? containerSlots(handler, player) : playerMain(handler, player);
		if (region.isEmpty()) return;

		// 1. merge partial stacks of the same item
		for (int i = 0; i < region.size(); i++) {
			Slot a = region.get(i);
			ItemStack sa = a.getStack();
			if (sa.isEmpty() || !sa.isStackable()) continue;
			for (int j = i + 1; j < region.size() && a.getStack().getCount() < a.getStack().getMaxCount(); j++) {
				Slot b = region.get(j);
				ItemStack sb = b.getStack();
				if (sb.isEmpty() || !ItemStack.areItemsAndComponentsEqual(a.getStack(), sb)) continue;
				click(client, handler, b);
				click(client, handler, a);
				if (!handler.getCursorStack().isEmpty()) click(client, handler, b);
			}
		}

		// 2. order: selection sort, each move is at most three clicks
		List<ItemStack> wanted = new ArrayList<>();
		for (Slot s : region) {
			if (!s.getStack().isEmpty()) wanted.add(s.getStack().copy());
		}
		wanted.sort(ORDER);
		for (int k = 0; k < wanted.size(); k++) {
			ItemStack want = wanted.get(k);
			Slot target = region.get(k);
			if (same(target.getStack(), want)) continue;
			Slot from = null;
			for (int p = k + 1; p < region.size(); p++) {
				if (same(region.get(p).getStack(), want)) {
					from = region.get(p);
					break;
				}
			}
			if (from == null) continue;
			click(client, handler, from);
			click(client, handler, target);
			if (!handler.getCursorStack().isEmpty()) click(client, handler, from);
			if (!handler.getCursorStack().isEmpty()) return; // something refused the stack: stop, never leave items on the cursor
		}
	}

	private static boolean same(ItemStack a, ItemStack b) {
		return a.getCount() == b.getCount() && ItemStack.areItemsAndComponentsEqual(a, b);
	}

	private static void click(MinecraftClient client, ScreenHandler handler, Slot slot) {
		client.interactionManager.clickSlot(handler.syncId, slot.id, 0, SlotActionType.PICKUP, client.player);
	}

	// ---------------------------------------------------------------- hotbar refill

	/**
	 * Client tick: when the last item of the selected hotbar stack was used up (block placed, food
	 * eaten, tool broken), the same item is swapped in from the inventory. Dropping a whole stack
	 * does not count: only a stack that had exactly one item left is refilled.
	 */
	public static void onTick(MinecraftClient client) {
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
