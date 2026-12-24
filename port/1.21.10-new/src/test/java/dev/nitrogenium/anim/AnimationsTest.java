package dev.nitrogenium.anim;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnimationsTest {
	private static int of(String space, String path) {
		return Animations.kind(ResourceLocation.fromNamespaceAndPath(space, path));
	}

	@Test
	void switches() {
		int water = of("minecraft", "block/water_still") & 7, lava = of("minecraft", "block/lava_flow") & 7, fire = of("minecraft", "block/fire_0") & 7, portal = of("minecraft", "block/nether_portal") & 7;
		assertEquals(4, java.util.Set.of(water, lava, fire, portal).size());
		assertEquals(water, of("minecraft", "block/water_flow") & 7);
		for (String f : new String[]{"soul_fire_1", "campfire_fire", "soul_campfire_fire"}) assertEquals(fire, of("minecraft", "block/" + f) & 7, f);
		for (String o : new String[]{"fire_coral", "fire_coral_fan", "sea_lantern", "campfire_log_lit"}) assertEquals(0, of("minecraft", "block/" + o) & 7, o);
		assertEquals(0, Animations.kind(null));
	}

	@Test
	void onlyTheGamesBlocksRest() {
		assertEquals(8, of("minecraft", "block/sea_lantern") & 8);
		assertEquals(0, of("othermod", "block/sea_lantern") & 8);
		assertEquals(0, of("minecraft", "item/clock") & 8);
	}
}
