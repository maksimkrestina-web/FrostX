package dev.nitrogenium.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Random;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import org.junit.jupiter.api.Test;

class AreaListTest {
	/** Rectangles that overlap always share a cell, also outside the grid. */
	@Test
	void overlappingRectanglesShareCells() {
		Random rnd = new Random(7);
		int overlaps = 0;
		for (int i = 0; i < 200_000; i++) {
			ScreenRectangle a = rect(rnd), b = rect(rnd);
			if (!a.intersects(b)) continue;
			overlaps++;
			assertEquals(true, (AreaList.cells(a) & AreaList.cells(b)) != 0, a + " " + b);
		}
		assertEquals(true, overlaps > 1000);
	}

	private static ScreenRectangle rect(Random rnd) {
		return new ScreenRectangle(rnd.nextInt(1100) - 150, rnd.nextInt(700) - 100, 1 + rnd.nextInt(300), 1 + rnd.nextInt(120));
	}
}
