package dev.nitrogenium.anim;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

/**
 * Moving textures. Each of them is copied into its atlas, in every size, several times a second, whether anybody looks at
 * it or not. Here the ones of the terrain rest while they are not in the picture: every section knows which moving
 * textures it shows, and whatever else draws with one (an item, a fire, a particle) leaves a note.
 */
public final class Animations {
	private static final int OTHER = 0, WATER = 1, LAVA = 2, FIRE = 3, PORTAL = 4, MAY_REST = 8;
	/** A texture goes on moving for so many ticks after it was used. */
	private static final int KEEP = 40;
	/** Numbers given out; all textures after that share the last one. */
	private static final int NUMBERS = 63;

	/** Which numbers belong to the sections there are now. */
	private static int epoch, count;
	private static volatile int tick;
	/** What the terrain shows. {@code known}: it is drawn by the mod, so the mask can be relied on. */
	private static volatile long shown;
	private static volatile boolean known;

	private Animations() {
	}

	/** All sections are made anew: numbers begin again. */
	public static synchronized void restart() {
		epoch++;
		count = 0;
		known = false;
	}

	/** Any thread. The bit of a texture in the mask of a section, 0 if it does not move. */
	public static long mask(TextureAtlasSprite sprite) {
		return (Object) sprite.contents() instanceof AnimatedTexture t && t.nitrogenium$moves() ? 1L << number(t) : 0L;
	}

	private static synchronized int number(AnimatedTexture t) {
		int n = t.nitrogenium$number();
		if (n >> 8 == epoch) return n & 255;
		n = Math.min(count++, NUMBERS);
		t.nitrogenium$number(epoch << 8 | n);
		return n;
	}

	/** Render thread, every frame: what the sections in the picture show; all bits if that is not known of one of them. */
	public static void shown(long mask) {
		shown = mask;
		known = true;
	}

	/** The game draws the terrain. */
	public static void unknown() {
		known = false;
	}

	/** Start of a client tick. */
	public static void tick() {
		tick++;
	}

	/** Something is drawn with this texture. */
	public static void used(TextureAtlasSprite sprite) {
		if ((Object) sprite.contents() instanceof AnimatedTexture t) used(t);
	}

	public static void used(AnimatedTexture t) {
		if (t.nitrogenium$moves()) t.nitrogenium$used(tick);
	}

	/** Whether a texture goes one step on in this tick. */
	public static boolean goesOn(AnimatedTexture t) {
		if (t == null) return true;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		boolean on = switch (t.nitrogenium$kind() & 7) {
			case WATER -> cfg.animateWater;
			case LAVA -> cfg.animateLava;
			case FIRE -> cfg.animateFire;
			case PORTAL -> cfg.animatePortal;
			default -> cfg.animateOther;
		};
		if (!on) return false;
		if (!cfg.animateOnlyVisible || !known || (t.nitrogenium$kind() & MAY_REST) == 0) return true;
		int n = t.nitrogenium$number();
		return n >> 8 == epoch && (shown >>> (n & 255) & 1) != 0 || tick - t.nitrogenium$used() < KEEP;
	}

	/** The switch a texture belongs to; only those of the game's own blocks may rest while nobody looks. */
	public static int kind(ResourceLocation name) {
		if (name == null) return OTHER;
		String path = name.getPath();
		int rest = "minecraft".equals(name.getNamespace()) && path.startsWith("block/") ? MAY_REST : 0;
		if (path.contains("water")) return WATER | rest;
		if (path.contains("lava")) return LAVA | rest;
		if (path.contains("nether_portal")) return PORTAL | rest;
		// fire_0, fire_1, campfire_fire; not fire_coral
		if (path.endsWith("fire") || path.contains("fire_0") || path.contains("fire_1")) return FIRE | rest;
		return OTHER | rest;
	}
}
