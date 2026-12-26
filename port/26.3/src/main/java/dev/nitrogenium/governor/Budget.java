package dev.nitrogenium.governor;

import dev.nitrogenium.core.detect.EnvironmentDetector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;

/**
 * How much of a frame new land may take where the game itself would do all of it at once. New chunks come in rows, a hundred sections
 * together; spread over a few frames nobody sees the difference, except that the picture no longer stops.
 */
public final class Budget {
	private static final long WAITING = 25_000_000L;
	private static int phone = -1;

	private Budget() {
	}

	private static boolean phone() {
		if (phone < 0) {
			try {
				phone = EnvironmentDetector.get().android() ? 1 : 0;
			} catch (Throwable t) {
				return false;
			}
		}
		return phone == 1;
	}

	/** Behind a loading screen or a menu nobody sees a long frame. */
	private static boolean unseen() {
		Minecraft c = Minecraft.getInstance();
		return c.gui.overlay() != null || c.level == null || c.gui.screen() instanceof LevelLoadingScreen;
	}

	/** Until when sections may be handed to the builders (nanoseconds as {@link System#nanoTime}). */
	public static long sections() {
		return System.nanoTime() + (unseen() ? WAITING : phone() ? 1_200_000L : 2_000_000L);
	}

	/** Until when finished sections may go to the graphics card. */
	public static long uploads() {
		return System.nanoTime() + (unseen() ? WAITING : phone() ? 2_000_000L : 3_000_000L);
	}

	/** Nanoseconds of a tick that chunks from the server may take, 7 ms in the game. */
	public static double packets(double usual) {
		return phone() ? Math.min(usual, 4_000_000.0) : usual;
	}
}
