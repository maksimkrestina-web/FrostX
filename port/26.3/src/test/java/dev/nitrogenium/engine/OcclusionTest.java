package dev.nitrogenium.engine;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OcclusionTest {
	private static final Grid.Listener NONE = new Grid.Listener() {
		@Override
		public void leaves(int slot) {
		}

		@Override
		public void enters(int x, int z) {
		}
	};

	private static Grid grid(int cx, int cz) {
		Grid g = new Grid(5, -4, 24);
		g.move(cx, cz, NONE);
		return g;
	}

	private static void all(Grid g, long links) {
		for (int z = g.centerZ - 5; z <= g.centerZ + 5; z++) for (int x = g.centerX - 5; x <= g.centerX + 5; x++) for (int y = -4; y < 20; y++) put(g, x, y, z, links);
	}

	private static void put(Grid g, int x, int y, int z, long links) {
		int s = g.slot(x, y, z);
		Grid.set(g.built, s);
		g.links[s] = links;
	}

	private static Occlusion.Result search(Grid g, int x, int y, int z, float blocks) {
		Occlusion.Result r = new Occlusion.Result(g);
		new Occlusion(g).search(r, x, y, z, false, blocks);
		return r;
	}

	@Test
	void slotsAreTheirOwnCoordinates() {
		Grid g = grid(-300, 77);
		for (int z = 72; z <= 82; z++) {
			for (int x = -305; x <= -295; x++) {
				for (int y = -4; y < 20; y++) {
					int s = g.slot(x, y, z);
					assertEquals(x, g.x(s));
					assertEquals(y, g.y(s));
					assertEquals(z, g.z(s));
				}
			}
		}
		assertEquals(-1, g.slot(-306, 0, 77));
		assertEquals(-1, g.slot(-300, 20, 77));
	}

	@Test
	void openWorldIsAllVisible() {
		Grid g = grid(3, -9);
		all(g, Grid.OPEN);
		assertEquals(11 * 11 * 24, search(g, 3, 4, -9, 1e6f).seen);
		// seen from above and from below the world too
		assertEquals(11 * 11 * 24, search(g, 3, 40, -9, 1e6f).seen);
		assertEquals(11 * 11 * 24, search(g, 3, -30, -9, 1e6f).seen);
		assertTrue(search(g, 3, 4, -9, 40f).seen < 11 * 11 * 24 / 2);
	}

	@Test
	void wallHidesWhatIsBehind() {
		Grid g = grid(0, 0);
		all(g, Grid.OPEN);
		for (int z = -5; z <= 5; z++) for (int y = -4; y < 20; y++) put(g, 2, y, z, 0);
		Occlusion.Result r = search(g, 0, 0, 0, 1e6f);
		assertTrue(Grid.has(r.reach, g.slot(2, 0, 0))); // the wall itself
		assertFalse(Grid.has(r.reach, g.slot(3, 0, 0)));
		assertTrue(Grid.has(r.reach, g.slot(-5, 19, 5)));
		// a hole in it: only what lies away from the camera behind it
		put(g, 2, 3, 1, Grid.OPEN);
		r = search(g, 0, 0, 0, 1e6f);
		assertTrue(Grid.has(r.reach, g.slot(3, 3, 1)));
		assertTrue(Grid.has(r.reach, g.slot(4, 4, 2)));
		assertFalse(Grid.has(r.reach, g.slot(4, 2, 1))); // one would have to look down again
	}

	@Test
	void sectionsWithoutAMeshAreAskedForNearestFirst() {
		Grid g = grid(0, 0);
		Occlusion.Result r = search(g, 0, 0, 0, 1e6f);
		assertEquals(1, r.missingCount); // nothing is known: only the camera's own section
		all(g, Grid.OPEN);
		for (int x = 1; x <= 5; x++) {
			int s = g.slot(x, 0, 0);
			Grid.clear(g.built, s);
			g.links[s] = 0;
		}
		r = search(g, 0, 0, 0, 1e6f);
		assertEquals(g.slot(1, 0, 0), r.missing[0]);
	}

	/** Every straight line through open sections must end in a section that was found. */
	@Test
	void neverHidesWhatALineReaches() {
		Random random = new Random(3);
		for (int round = 0; round < 20; round++) {
			Grid g = grid(0, 0);
			for (int z = -5; z <= 5; z++) for (int x = -5; x <= 5; x++) for (int y = -4; y < 20; y++) put(g, x, y, z, random.nextInt(100) < 45 ? 0 : Grid.OPEN);
			put(g, 0, 5, 0, Grid.OPEN);
			Occlusion.Result r = search(g, 0, 5, 0, 1e6f);
			for (int i = 0; i < 3000; i++) {
				double x = random.nextDouble(), y = 5 + random.nextDouble(), z = random.nextDouble();
				double dx = random.nextGaussian(), dy = random.nextGaussian(), dz = random.nextGaussian(), l = Math.sqrt(dx * dx + dy * dy + dz * dz) * 200;
				int px = 0, py = 5, pz = 0;
				for (int k = 0; k < 2000; k++) {
					x += dx / l;
					y += dy / l;
					z += dz / l;
					int nx = (int) Math.floor(x), ny = (int) Math.floor(y), nz = (int) Math.floor(z);
					int s = g.slot(nx, ny, nz);
					if (s < 0) break;
					if (Math.abs(nx - px) + Math.abs(ny - py) + Math.abs(nz - pz) > 1) break; // over an edge: the step was too long
					assertTrue(Grid.has(r.reach, s));
					if (g.links[s] == 0) break;
					px = nx;
					py = ny;
					pz = nz;
				}
			}
		}
	}
}
