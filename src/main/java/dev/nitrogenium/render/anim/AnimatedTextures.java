package dev.nitrogenium.render.anim;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.resources.ResourceLocation;

/**
 * Per-category switches for animated block textures. Every animated sprite advances each tick and,
 * when its frame changes, is copied into the atlas with its own draw (1.21.11 animates on the GPU);
 * a switched-off category simply stays on its current frame, which removes those copies.
 */
public final class AnimatedTextures {
	public static final byte OTHER = 0, WATER = 1, LAVA = 2, FIRE = 3, PORTAL = 4;

	private AnimatedTextures() {
	}

	public static byte category(ResourceLocation spriteId) {
		if (spriteId == null) return OTHER;
		String path = spriteId.getPath();
		if (path.contains("water")) return WATER;
		if (path.contains("lava")) return LAVA;
		if (path.contains("nether_portal")) return PORTAL;
		// fire_0/1, soul_fire_0/1, campfire_fire, soul_campfire_fire; not fire_coral
		if (path.endsWith("fire") || path.contains("fire_0") || path.contains("fire_1")) return FIRE;
		return OTHER;
	}

	public static boolean enabled(byte category) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return switch (category) {
			case WATER -> cfg.animateWater;
			case LAVA -> cfg.animateLava;
			case FIRE -> cfg.animateFire;
			case PORTAL -> cfg.animatePortal;
			default -> cfg.animateOther;
		};
	}
}
