package dev.nitrogenium.render.anim;

import net.minecraft.resources.Identifier;

/**
 * Animated block textures that only terrain uses (water, lava, nether portal) can pause while no drawn
 * section contains them. That needs the sprites of every drawn section, which only Nitrogenium's own
 * terrain renderer records; until it exists on this version they always animate.
 */
public final class AnimationVisibility {
	/** Sprites tracked, by bit. Only textures nothing but terrain draws. */
	static final String[] TRACKED = {"block/water_still", "block/water_flow", "block/lava_still", "block/lava_flow", "block/nether_portal"};

	private AnimationVisibility() {
	}

	/** Bit of a sprite id, or -1 if it is not tracked. */
	public static byte bitOf(Identifier id) {
		if (id == null || !"minecraft".equals(id.getNamespace())) return -1;
		String path = id.getPath();
		for (int i = 0; i < TRACKED.length; i++) {
			if (TRACKED[i].equals(path)) return (byte) i;
		}
		return -1;
	}

	/** Client tick: whether the animator of the tracked sprite {@code bit} advances (-1: not tracked). */
	public static boolean shouldTick(int bit) {
		return true;
	}
}
