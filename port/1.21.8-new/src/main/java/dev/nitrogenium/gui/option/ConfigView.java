package dev.nitrogenium.gui.option;

import dev.nitrogenium.config.NitrogeniumConfig;

import java.util.function.Supplier;

/**
 * The config instance the options screen's getters and setters work on. Normally the live config;
 * while {@link #readDefault} runs it is a fresh default config, so an option's own getter tells its
 * default value without every option having to declare one.
 * <p>
 * Only the options screen goes through this view (render thread). The game itself keeps reading
 * {@link NitrogeniumConfig#get()}, which this class never swaps, so worker threads can never see
 * default values in place of the player's.
 */
public final class ConfigView {
	private static NitrogeniumConfig override;
	private static NitrogeniumConfig defaults;

	private ConfigView() {
	}

	public static NitrogeniumConfig get() {
		NitrogeniumConfig o = override;
		return o != null ? o : NitrogeniumConfig.get();
	}

	/** The getter's value in a default config. */
	public static <T> T readDefault(Supplier<T> getter) {
		if (defaults == null) {
			defaults = new NitrogeniumConfig();
			defaults.sanitize();
		}
		NitrogeniumConfig before = override;
		override = defaults;
		try {
			return getter.get();
		} finally {
			override = before;
		}
	}
}
