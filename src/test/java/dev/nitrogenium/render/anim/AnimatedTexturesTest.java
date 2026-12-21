package dev.nitrogenium.render.anim;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnimatedTexturesTest {
	private static byte of(String path) {
		return AnimatedTextures.category(Identifier.fromNamespaceAndPath("minecraft", path));
	}

	@Test
	void categories() {
		assertEquals(AnimatedTextures.WATER, of("block/water_still"));
		assertEquals(AnimatedTextures.WATER, of("block/water_flow"));
		assertEquals(AnimatedTextures.LAVA, of("block/lava_flow"));
		assertEquals(AnimatedTextures.FIRE, of("block/fire_0"));
		assertEquals(AnimatedTextures.FIRE, of("block/soul_fire_1"));
		assertEquals(AnimatedTextures.FIRE, of("block/campfire_fire"));
		assertEquals(AnimatedTextures.FIRE, of("block/soul_campfire_fire"));
		assertEquals(AnimatedTextures.PORTAL, of("block/nether_portal"));
		assertEquals(AnimatedTextures.OTHER, of("block/fire_coral"));
		assertEquals(AnimatedTextures.OTHER, of("block/fire_coral_fan"));
		assertEquals(AnimatedTextures.OTHER, of("block/sea_lantern"));
		assertEquals(AnimatedTextures.OTHER, of("block/campfire_log_lit"));
		assertEquals(AnimatedTextures.OTHER, AnimatedTextures.category(null));
	}

	@Test
	void visibilityTracksOnlyTerrainOnlySprites() {
		assertEquals(0, AnimationVisibility.bitOf(Identifier.fromNamespaceAndPath("minecraft", "block/water_still")));
		assertEquals(3, AnimationVisibility.bitOf(Identifier.fromNamespaceAndPath("minecraft", "block/lava_flow")));
		assertEquals(4, AnimationVisibility.bitOf(Identifier.fromNamespaceAndPath("minecraft", "block/nether_portal")));
		// fire burns on mobs, sea lanterns show in the inventory: never paused
		assertEquals(-1, AnimationVisibility.bitOf(Identifier.fromNamespaceAndPath("minecraft", "block/fire_0")));
		assertEquals(-1, AnimationVisibility.bitOf(Identifier.fromNamespaceAndPath("minecraft", "block/sea_lantern")));
		assertEquals(-1, AnimationVisibility.bitOf(Identifier.fromNamespaceAndPath("othermod", "block/water_still")));
		assertEquals(-1, AnimationVisibility.bitOf(null));
		// before any frame: everything animates
		org.junit.jupiter.api.Assertions.assertTrue(AnimationVisibility.shouldTick(-1));
	}
}
