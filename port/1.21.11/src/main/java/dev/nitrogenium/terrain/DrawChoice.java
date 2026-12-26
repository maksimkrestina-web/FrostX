package dev.nitrogenium.terrain;

import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.DrawWay;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Who draws the world, and how. What is fastest differs from device to device: on PCs the engine with all blocks in a few
 * commands, on phones, where every command goes through a translator, sometimes the game itself. "Auto" takes what was
 * measured on this device ({@link dev.nitrogenium.bench.Benchmark#startChoice}); before that the engine on PCs and the game
 * on phones, where it was faster on the first one measured.
 */
public final class DrawChoice {
	/** Counts up when the ways themselves change and an old measurement says nothing any more. */
	private static final int EDITION = 1;
	private static String device;
	private static boolean asked;

	private DrawChoice() {
	}

	/** This device with this version of the game. */
	public static String device() {
		if (device != null) return device;
		EnvironmentInfo env = EnvironmentDetector.get();
		String s = env.glRenderer() + " | " + env.backend() + " | " + FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?")
				+ " | " + EDITION;
		return env.glProbed() ? device = s : s;
	}

	/** Whether this device was measured. */
	public static boolean measured() {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return cfg.autoWay != null && device().equals(cfg.autoWayFor);
	}

	/** The way in force. */
	public static DrawWay way() {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return switch (cfg.drawBackend) {
			case VANILLA -> DrawWay.GAME;
			case REGIONS -> DrawWay.REGIONS;
			case AUTO -> {
				DrawWay w = measured() ? cfg.autoWay : EnvironmentDetector.get().android() ? DrawWay.GAME : DrawWay.ALL;
				// the shadows of the built-in shaders are drawn from the engine's blocks
				yield w == DrawWay.GAME && cfg.shaders.enabled ? engine() : w;
			}
		};
	}

	/** The engine's way that suits the device best, going by its kind. */
	public static DrawWay engine() {
		return EnvironmentDetector.get().android() ? DrawWay.SINGLE : DrawWay.ALL;
	}

	/** On phones, once: whether the player should be asked to let the mod find out. */
	public static boolean ask() {
		if (asked || !EnvironmentDetector.get().android() || !Compat.ownTerrain()) return false;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return cfg.drawBackend == NitrogeniumConfig.DrawBackend.AUTO && !measured() && !device().equals(cfg.autoWayAsked);
	}

	public static void asked() {
		asked = true;
		NitrogeniumConfig.get().autoWayAsked = device();
		NitrogeniumConfig.save();
	}
}
