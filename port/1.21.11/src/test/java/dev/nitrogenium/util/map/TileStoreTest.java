package dev.nitrogenium.util.map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TileStoreTest {
	private static void fill(TileStore s, int cx, int cz, int height, int rgb) {
		TileStore.Tile t = s.getOrCreate(cx, cz);
		for (int i = 0; i < 256; i++) {
			t.flags[i] = (byte) TileStore.KNOWN;
			t.height[i] = height;
			t.rgb[i] = rgb;
		}
		s.changed(t);
	}

	@Test
	void composeCopiesKnownColumnsAndLeavesHolesTransparent() {
		TileStore s = new TileStore(16);
		fill(s, 0, 0, 64, 0x406020);
		int[] out = new int[32 * 32];
		int found = s.compose(out, -8, -8, 32, 32);
		assertEquals(1, found);
		assertEquals(0, out[0]);                       // (-8,-8): no tile
		assertTrue((out[8 * 32 + 8] >>> 24) == 0xFF);  // (0,0): opaque
		assertEquals(0, out[31 * 32 + 31]);            // (23,23): no tile
	}

	@Test
	void shadingIsCachedUntilANeighbourChanges() {
		TileStore s = new TileStore(16);
		fill(s, 0, 0, 64, 0x406020);
		TileStore.Tile t = s.get(0, 0);
		int[] first = s.shaded(t).clone();
		long stamp = t.shadedStamp;
		s.shaded(t);
		assertEquals(stamp, t.shadedStamp);
		// a taller chunk to the north darkens the north edge of this one (slope away from the light)
		fill(s, 0, -1, 90, 0x406020);
		int[] second = s.shaded(t);
		assertTrue(t.shadedStamp != stamp);
		assertTrue((second[0] & 0xFF00) < (first[0] & 0xFF00));
		assertEquals(first[16 * 8 + 8], second[16 * 8 + 8]); // the middle does not see the neighbour
	}

	@Test
	void leastRecentlyUsedTilesAreDropped() {
		TileStore s = new TileStore(3);
		fill(s, 0, 0, 64, 1);
		fill(s, 1, 0, 64, 1);
		fill(s, 2, 0, 64, 1);
		s.get(0, 0); // touch
		fill(s, 3, 0, 64, 1);
		assertEquals(3, s.size());
		assertNull(s.get(1, 0));
		assertTrue(s.get(0, 0) != null);
	}

	@Test
	void heightsAndDirtyFlags() {
		TileStore s = new TileStore(8);
		fill(s, -1, -1, 70, 1);
		assertEquals(70, s.heightAt(-5, -3));
		assertEquals(MapPainter.NONE, s.heightAt(5, 5));
		s.markDirty(-1, -1);
		assertTrue(s.get(-1, -1).dirty);
		int rev = s.revision;
		s.changed(s.get(-1, -1));
		assertEquals(rev + 1, s.revision);
		assertTrue(!s.get(-1, -1).dirty);
		assertNotSame(null, s.get(-1, -1));
		assertSame(s.get(-1, -1), s.getOrCreate(-1, -1));
	}
}
