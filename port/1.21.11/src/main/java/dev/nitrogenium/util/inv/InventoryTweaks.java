package dev.nitrogenium.util.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.mixin.inv.HandledScreenAccessor;
import dev.nitrogenium.util.Ui;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Putting things in order: buttons in the windows of chests and of one's own inventory that sort, put away what the chest already
 * has, and take everything; and a new stack in the hand when the old one is used up. All of it with the clicks a player would make,
 * so it works on every server.
 */
public final class InventoryTweaks {
	public enum Order { KIND, NAME, AMOUNT }

	private static final ClickQueue QUEUE = new ClickQueue();
	private static final int BUTTON = 12;
	private static int slotBefore = -1;
	private static ItemStack before = ItemStack.EMPTY;

	private InventoryTweaks() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register(InventoryTweaks::opened);
	}

	// ---------------------------------------------------------------- buttons

	private static void opened(Minecraft client, Screen screen, int width, int height) {
		SlotLocks.choose(false);
		if (!(screen instanceof AbstractContainerScreen<?> window) || screen instanceof CreativeModeInventoryScreen) return;
		boolean chest = isChest(window.getMenu());
		if (chest) ChestSearch.opened(client, window);
		List<Slot> own = own(window.getMenu(), client.player);
		if (!NitrogeniumConfig.get().sortButton || own.isEmpty() && !chest) return;
		HandledScreenAccessor at = (HandledScreenAccessor) window;
		int right = at.nitrogenium$x() + at.nitrogenium$backgroundWidth() - 3, top = at.nitrogenium$y() + 3;
		List<AbstractWidget> all = Screens.getButtons(screen);
		if (chest) {
			int x = right - BUTTON;
			all.add(button(x, top, Glyph.SORT, "nitrogenium.inv.sort", b -> sort(client, window, false)));
			all.add(button(x -= BUTTON + 1, top, Glyph.PUT, "nitrogenium.inv.deposit", b -> deposit(client, window)));
			all.add(button(x -= BUTTON + 1, top, Glyph.TAKE, "nitrogenium.inv.take_all", b -> takeAll(client, window)));
			if (NitrogeniumConfig.get().chestSearch) all.add(button(x - BUTTON - 1, top, Glyph.SEARCH, "nitrogenium.inv.search", b -> b.lit(ChestSearch.toggle())));
		}
		if (own.isEmpty()) return;
		// those of the inventory stand above it, or at the top if it is the only one
		int y = chest ? at.nitrogenium$y() + own.get(0).y - 14 : top;
		all.add(button(right - BUTTON, y, Glyph.SORT, chest ? "nitrogenium.inv.sort_own" : "nitrogenium.inv.sort", b -> sort(client, window, true)));
		if (NitrogeniumConfig.get().slotLocks) all.add(button(right - BUTTON * 2 - 1, y, Glyph.LOCK, "nitrogenium.inv.lock", b -> {
			SlotLocks.choose(!SlotLocks.choosing());
			b.lit(SlotLocks.choosing());
		}));
	}

	private static CryoButton button(int x, int y, Glyph sign, String text, Consumer<CryoButton> action) {
		return new CryoButton(x, y, BUTTON, BUTTON, Component.translatable(text), action).sign(sign).tooltip(Component.translatable(text));
	}

	// ---------------------------------------------------------------- slots

	/** Chests, barrels, boxes: things only lie there, their order means nothing. */
	private static boolean isChest(AbstractContainerMenu m) {
		return m instanceof ChestMenu || m instanceof ShulkerBoxMenu;
	}

	private static List<Slot> chest(AbstractContainerMenu m, LocalPlayer p) {
		List<Slot> out = new ArrayList<>();
		for (Slot s : m.slots) if (s.container != p.getInventory()) out.add(s);
		return out;
	}

	/** The 27 slots above the hotbar, without the locked ones. */
	private static List<Slot> own(AbstractContainerMenu m, LocalPlayer p) {
		List<Slot> out = new ArrayList<>();
		if (p == null) return out;
		for (Slot s : m.slots) if (s.container == p.getInventory() && s.getContainerSlot() >= 9 && s.getContainerSlot() < 36 && !SlotLocks.locked(s)) out.add(s);
		return out;
	}

	/** The menu if something can be done with it now. */
	private static AbstractContainerMenu free(Minecraft client, AbstractContainerScreen<?> window) {
		AbstractContainerMenu m = window.getMenu();
		return client.player == null || client.gameMode == null || !QUEUE.isEmpty() || !m.getCarried().isEmpty() ? null : m;
	}

	/** Into the chest with everything it already has some of. */
	public static void deposit(Minecraft client, AbstractContainerScreen<?> window) {
		AbstractContainerMenu m = free(client, window);
		if (m == null || !isChest(m)) return;
		List<Slot> there = chest(m, client.player);
		for (Slot s : own(m, client.player)) {
			ItemStack mine = s.getItem();
			if (!mine.isEmpty() && there.stream().anyMatch(t -> ItemStack.isSameItemSameComponents(t.getItem(), mine))) QUEUE.move(m, s);
		}
	}

	/** Out of it with everything; with a search only what was found. */
	public static void takeAll(Minecraft client, AbstractContainerScreen<?> window) {
		AbstractContainerMenu m = free(client, window);
		if (m == null || !isChest(m)) return;
		for (Slot s : chest(m, client.player)) if (s.hasItem() && ChestSearch.finds(s.getItem())) QUEUE.move(m, s);
	}

	public static void sort(Minecraft client, AbstractContainerScreen<?> window) {
		sort(client, window, false);
	}

	/** @param own one's own inventory even if a chest is open */
	public static void sort(Minecraft client, AbstractContainerScreen<?> window, boolean own) {
		AbstractContainerMenu m = free(client, window);
		if (m == null) return;
		List<Slot> region = isChest(m) && !own ? chest(m, client.player) : own(m, client.player);
		// each thing gets a number, its place in the order another
		List<ItemStack> kinds = new ArrayList<>();
		kinds.add(ItemStack.EMPTY);
		int[] kind = new int[region.size()], count = new int[region.size()];
		for (int i = 0; i < kind.length; i++) {
			ItemStack s = region.get(i).getItem();
			if (s.isEmpty()) continue;
			int k = 1;
			while (k < kinds.size() && !ItemStack.isSameItemSameComponents(kinds.get(k), s)) k++;
			if (k == kinds.size()) kinds.add(s.copyWithCount(1));
			kind[i] = k;
			count[i] = s.getCount();
		}
		int n = kinds.size();
		int[] most = new int[n], rank = new int[n], sum = new int[n];
		for (int i = 0; i < kind.length; i++) sum[kind[i]] += count[i];
		Integer[] order = new Integer[n - 1];
		for (int k = 1; k < n; k++) {
			most[k] = Math.max(1, kinds.get(k).getMaxStackSize());
			order[k - 1] = k;
		}
		Comparator<Integer> name = Comparator.comparing(k -> kinds.get(k).getHoverName().getString(), String.CASE_INSENSITIVE_ORDER);
		// the game counts its things in the order of the creative inventory
		Comparator<Integer> by = switch (NitrogeniumConfig.get().sortOrder) {
			case NAME -> name;
			case AMOUNT -> Comparator.<Integer>comparingInt(k -> -sum[k]).thenComparing(name);
			case KIND -> Comparator.<Integer>comparingInt(k -> BuiltInRegistries.ITEM.getId(kinds.get(k).getItem())).thenComparing(name);
		};
		Arrays.sort(order, by);
		for (int r = 0; r < order.length; r++) rank[order[r]] = r;
		for (SortPlanner.Click c : new SortPlanner(kind, count, most, rank).plan()) QUEUE.click(m, region.get(c.index()), c.expectedCount(), region);
	}

	/** Clicks are still on their way. */
	public static boolean busy() {
		return !QUEUE.isEmpty();
	}

	// ---------------------------------------------------------------- a new stack in the hand

	public static void onTick(Minecraft client) {
		QUEUE.send(client);
		LocalPlayer p = client.player;
		if (p == null || client.gameMode == null) {
			forget();
			return;
		}
		Inventory inv = p.getInventory();
		int slot = Ui.selected(inv);
		ItemStack now = inv.getItem(slot);
		// only if there was exactly one left: a whole stack that is gone was thrown away or moved
		if (now.isEmpty() && slot == slotBefore && before.getCount() == 1 && NitrogeniumConfig.get().autoRefill && Ui.noScreen(client) && p.isAlive()) {
			refill(client, p, inv, slot);
			now = inv.getItem(slot);
		}
		slotBefore = slot;
		before = now.isEmpty() ? ItemStack.EMPTY : now.copy();
	}

	private static void refill(Minecraft client, LocalPlayer p, Inventory inv, int slot) {
		int from = -1;
		// the inventory first, then the rest of the hotbar
		for (int i = 9; i < 45 && from < 0; i++) {
			int at = i < 36 ? i : i - 36;
			if (at != slot && !SlotLocks.locked(at) && fits(inv.getItem(at))) from = at;
		}
		if (from >= 0) Ui.swap(client, p.inventoryMenu.containerId, from < 9 ? 36 + from : from, slot);
	}

	/** A tool may be worn, everything else has to be the same. */
	private static boolean fits(ItemStack s) {
		return !s.isEmpty() && (before.isDamageableItem() ? s.is(before.getItem()) : ItemStack.isSameItemSameComponents(s, before));
	}

	/** What is in the hand is thrown away on purpose. */
	public static void onDrop() {
		before = ItemStack.EMPTY;
	}

	private static void forget() {
		slotBefore = -1;
		before = ItemStack.EMPTY;
	}

	/** Leaving the world. */
	public static void reset() {
		QUEUE.clear();
		forget();
	}
}
