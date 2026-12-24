package dev.nitrogenium;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared constants. This class must stay free of Minecraft types because it is
 * also used by {@link dev.nitrogenium.compat.NitrogeniumMixinPlugin} before the game loads.
 */
public final class Nitrogenium {
	public static final String MOD_ID = "nitrogenium";
	public static final String NAME = "Nitrogenium";
	public static final Logger LOGGER = LoggerFactory.getLogger(NAME);

	private Nitrogenium() {
	}
}
