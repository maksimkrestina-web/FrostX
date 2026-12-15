package dev.frostx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shared constants. This class must stay free of Minecraft types because it is
 * also used by {@link dev.frostx.compat.FrostXMixinPlugin} before the game loads.
 */
public final class FrostX {
	public static final String MOD_ID = "frostx";
	public static final String NAME = "FrostX";
	public static final Logger LOGGER = LoggerFactory.getLogger(NAME);

	private FrostX() {
	}
}
