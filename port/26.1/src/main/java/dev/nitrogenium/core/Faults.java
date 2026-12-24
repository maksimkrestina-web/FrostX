package dev.nitrogenium.core;

import dev.nitrogenium.Nitrogenium;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Parts of the mod that switched themselves off after an error. The game goes on without them, but
 * the player is told once which part is gone, instead of wondering why something stopped working.
 */
public final class Faults {
	private static final Set<String> SEEN = new LinkedHashSet<>();
	private static final ArrayDeque<String> TO_SHOW = new ArrayDeque<>();
	private static int delay;

	private Faults() {
	}

	/** Any thread. {@code id} has a name under {@code nitrogenium.fault.<id>}. */
	public static synchronized void report(String id) {
		if (SEEN.add(id)) TO_SHOW.add(id);
	}

	public static synchronized String[] ids() {
		return SEEN.toArray(new String[0]);
	}

	/** Client tick: one message at a time, once the world is on screen. */
	public static void onTick(Minecraft client) {
		if (client.player == null || --delay > 0) return;
		String id;
		synchronized (Faults.class) {
			id = TO_SHOW.poll();
		}
		if (id == null) return;
		delay = 100;
		dev.nitrogenium.util.Ui.chat(client, Component.translatable("nitrogenium.fault", Component.translatable("nitrogenium.fault." + id))
				.withStyle(ChatFormatting.GOLD));
		Nitrogenium.LOGGER.warn("[Nitrogenium] Switched off after an error: {}", id);
	}
}
