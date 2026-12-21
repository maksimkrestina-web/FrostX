package dev.nitrogenium.governor;

import dev.nitrogenium.config.NitrogeniumConfig;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.lang.management.MemoryUsage;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Early warnings before the device gets in the way: memory almost full (a crash or long freezes
 * follow), the phone overheating (the system will throttle it), the battery running low. Checked
 * every 5 seconds, each warning at most once every 5 minutes, shown above the hotbar.
 * <p>
 * Memory is judged by what is left <i>after</i> the last collection of the old generation (the
 * heap pools' collection usage), which is what actually runs out. Plain heap usage climbs towards
 * the maximum between collections on a healthy game, so it is only a fallback for JREs without
 * memory pool beans, and needs three high readings in a row there. Nothing here triggers a
 * collection. Temperatures and the battery level come from {@link ThermalProbe}'s background
 * thread; this class never reads files on the game thread.
 */
public final class HealthWarnings {
	private static final long REPEAT_MS = 5 * 60_000L;
	/** Live data share of the heap after a full or mixed collection that means trouble. */
	private static final double AFTER_GC_LIMIT = 0.85;
	private static final double USED_LIMIT = 0.9;
	private static int ticks;
	private static long lastMemory, lastHeat, lastBattery;
	private static int memoryStrikes;
	private static MemoryPoolMXBean[] oldPools;
	private static boolean poolsChecked;

	private HealthWarnings() {
	}

	public static void onTick(Minecraft client) {
		if (!NitrogeniumConfig.get().healthWarnings || client.player == null || client.gui == null) return;
		if (++ticks % 100 != 0) return;
		long now = System.currentTimeMillis();
		int memory = memoryWarningPercent();
		if (memory > 0 && now - lastMemory > REPEAT_MS) {
			lastMemory = now;
			show(client, Component.translatable("nitrogenium.warn.memory", memory));
			return;
		}
		if (ThermalProbe.isHot() && now - lastHeat > REPEAT_MS) {
			lastHeat = now;
			show(client, Component.translatable("nitrogenium.warn.heat"));
			return;
		}
		int battery = ThermalProbe.batteryPercent();
		if (battery >= 0 && battery <= 15 && now - lastBattery > REPEAT_MS) {
			lastBattery = now;
			show(client, Component.translatable("nitrogenium.warn.battery", battery));
		}
	}

	/** Percent of the heap in use when a memory warning is due, otherwise 0. */
	private static int memoryWarningPercent() {
		MemoryPoolMXBean[] pools = oldPools();
		if (pools.length > 0) {
			long used = 0, max = 0;
			for (MemoryPoolMXBean p : pools) {
				MemoryUsage after = p.getCollectionUsage();
				if (after == null) continue;
				long m = after.getMax() > 0 ? after.getMax() : 0;
				if (m == 0) continue;
				used += after.getUsed();
				max += m;
			}
			// used == 0: the old generation has not been collected yet, so there is no after-GC figure
			if (max > 0 && used > 0) {
				double share = used / (double) max;
				memoryStrikes = share > AFTER_GC_LIMIT ? memoryStrikes + 1 : 0;
				return memoryStrikes >= 2 ? (int) Math.round(share * 100) : 0;
			}
		}
		Runtime rt = Runtime.getRuntime();
		double used = (rt.totalMemory() - rt.freeMemory()) / (double) rt.maxMemory();
		memoryStrikes = used > USED_LIMIT ? memoryStrikes + 1 : 0;
		return memoryStrikes >= 3 ? (int) Math.round(used * 100) : 0;
	}

	/**
	 * Heap pools holding long-lived data: "G1 Old Gen", "PS Old Gen", "Tenured Gen", and the single
	 * heap pool of ZGC / Shenandoah ("ZHeap", "ZGC Old Generation", "Shenandoah"). Young pools are
	 * left out: they are emptied by every collection.
	 */
	private static MemoryPoolMXBean[] oldPools() {
		if (poolsChecked) return oldPools;
		poolsChecked = true;
		oldPools = new MemoryPoolMXBean[0];
		try {
			List<MemoryPoolMXBean> all = ManagementFactory.getMemoryPoolMXBeans();
			java.util.ArrayList<MemoryPoolMXBean> old = new java.util.ArrayList<>();
			for (MemoryPoolMXBean p : all) {
				if (p.getType() != MemoryType.HEAP || !p.isCollectionUsageThresholdSupported()) continue;
				String n = p.getName();
				if (n.contains("Eden") || n.contains("Survivor") || n.contains("Young")) continue;
				old.add(p);
			}
			oldPools = old.toArray(new MemoryPoolMXBean[0]);
		} catch (Throwable ignored) {
			// no java.management (some Android JREs): fall back to plain heap usage
		}
		return oldPools;
	}

	private static void show(Minecraft client, Component text) {
		client.gui.hud.setOverlayMessage(text.copy().withStyle(ChatFormatting.GOLD), false);
	}
}
