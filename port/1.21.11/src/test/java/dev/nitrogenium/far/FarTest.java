package dev.nitrogenium.far;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class FarTest {
	private static final int GRASS = 1, STONE = 2, WATER = 3, PLANT = 4, FENCE = 5;

	private static Coarser.Colours one(int colour) {
		return new Coarser.Colours() {
			@Override
			public int colour(int matter, boolean side) {
				return matter == PLANT ? 0xff0000 : colour;
			}

			@Override
			public int hides(int matter) {
				return 64;
			}
		};
	}

	private static final Shell.Skin SKIN = new Shell.Skin() {
		@Override
		public long skin(int matter, int side) {
			return matter;
		}

		@Override
		public boolean plant(int matter) {
			return matter == PLANT;
		}
	};

	private static Field.Columns hills(int seed) {
		Field.Columns c = new Field.Columns(16);
		Random r = new Random(seed);
		for (int i = 0; i < 256; i++) {
			int h = 60 + r.nextInt(8);
			if (h < 63) c.add(Field.run(WATER, 0, 7, Field.WATER, h, 63));
			else c.add(Field.run(GRASS, r.nextInt(6), 7, Field.SOLID, h - 1, h));
			c.add(Field.run(STONE, 0, 1, Field.SOLID, -64, h < 63 ? h : h - 1));
			c.next();
		}
		return c;
	}

	private static Field.Columns flat(int height) {
		Field.Columns c = new Field.Columns(16);
		for (int i = 0; i < 256; i++) {
			c.add(Field.run(GRASS, 0, 7, Field.SOLID, 0, height));
			c.next();
		}
		return c;
	}

	private static Field full(int height) {
		Field f = Field.EMPTY;
		for (int i = 0; i < 16; i++) f = f.with((i & 3) << 4, (i >> 2) << 4, flat(height));
		return f;
	}

	@Test
	void runKeepsItsNumbers() {
		long r = Field.run(0xabcdef, 5, 7, Field.GLOW, -2032, 2031);
		assertEquals(0xabcdef, Field.matter(r));
		assertEquals(5, Field.lamp(r));
		assertEquals(7, Field.sky(r));
		assertEquals(Field.GLOW, Field.kind(r));
		assertEquals(-2032, Field.bottom(r));
		assertEquals(2031, Field.top(r));
		assertEquals(-2040, Field.bottom(Coarser.longer(r, -2040)));
	}

	@Test
	void keysTakeNegativePlaces() {
		for (int k : new int[]{0, 1, -1, 12345, -468750, 468750}) {
			long key = Store.key(8, k, -k);
			assertEquals(8, Store.level(key));
			assertEquals(k, Store.x(key));
			assertEquals(-k, Store.z(key));
		}
	}

	@Test
	void packedFieldComesBack() {
		Field f = Field.EMPTY;
		for (int i = 0; i < 9; i++) f = f.with((i % 4) << 4, (i / 4) << 4, hills(i));
		Field g = Pack.unpack(Pack.pack(f));
		assertNotNull(g);
		assertArrayEquals(f.start, g.start);
		assertArrayEquals(f.runs, g.runs);
		assertNull(Pack.unpack(new byte[]{1, 2, 3}));
	}

	@Test
	void sameColumnsChangeNothing() {
		Field f = Field.EMPTY.with(16, 32, hills(4));
		assertSame(f, f.with(16, 32, hills(4)));
		assertNotSame(f, f.with(16, 32, hills(5)));
	}

	@Test
	void worldSurvivesOnDisk(@TempDir Path dir) {
		Store s = new Store(dir, 8);
		for (int i = 0; i < 40; i++) s.put(i - 20, i / 3, 0, 0, hills(i));
		for (int i = 0; i < 40; i++) s.put(i - 20, i / 3, 16, 0, hills(i + 99));
		assertTrue(s.spread(one(0x336699), f -> true));
		s.close();
		Store t = new Store(dir, 8);
		for (int i = 0; i < 40; i++) assertArrayEquals(Field.EMPTY.with(0, 0, hills(i)).with(16, 0, hills(i + 99)).runs, t.get(0, i - 20, i / 3).runs);
		assertFalse(t.get(1, -10, 0).isEmpty());
		t.close();
	}

	@Test
	void whatTheCoarserLevelsMissedIsMadeUpFor(@TempDir Path dir) {
		Store s = new Store(dir, 8);
		s.put(0, 0, 0, 0, flat(70));
		assertFalse(s.spread(one(0), f -> false));
		s.close();
		Store t = new Store(dir, 8);
		assertTrue(t.get(1, 0, 0).isEmpty());
		assertTrue(t.spread(one(0x808080), f -> true));
		assertFalse(t.get(1, 0, 0).isEmpty());
		t.close();
	}

	@Test
	void damagedFieldCountsAsMissing(@TempDir Path dir) throws Exception {
		Path p = dir.resolve("r");
		byte[] data = new byte[1000];
		new Random(1).nextBytes(data);
		try (RegionFile r = new RegionFile(p)) {
			for (int k = 0; k < 5; k++) for (int i = 0; i < 20; i++) r.write(i, data);
		}
		byte[] all = Files.readAllBytes(p);
		assertTrue(all.length < 40_000, "free places are used again");
		try (RegionFile r = new RegionFile(p)) {
			assertArrayEquals(data, r.read(7));
			assertNull(r.read(30));
		}
		for (int i = 2048; i < all.length; i += 100) all[i] ^= 1;
		Files.write(p, all);
		try (RegionFile r = new RegionFile(p)) {
			assertNull(r.read(7));
		}
	}

	@Test
	void flatGroundStaysFlatAndSmall() {
		Field f = full(70);
		Shell.Mesh m = new Shell().make(f, new Field[]{f, f, f, f}, 0, null, 0, 9999, 0);
		// one top; at the borders a strip of one block against gaps to other levels
		assertEquals(5, m.quads());
		assertEquals(5, new Shell().make(f, new Field[4], 0, null, 0, 9999, 0).quads());
		Field up = Field.EMPTY;
		Coarser c = new Coarser();
		for (int q = 0; q < 4; q++) up = up.with((q & 1) << 5, (q >> 1) << 5, c.quarter(f, 0, one(0x55aa33)));
		assertEquals(Field.N * Field.N, up.runs.length);
		assertEquals(0x55aa33, Field.matter(up.runs[0]));
		assertEquals(70, up.height(5, 5, 0));
		assertEquals(40, Shell.cut(f, 40).height(1, 1, 0));
	}

	@Test
	void singleBlockHasSixSides() {
		Field.Columns c = new Field.Columns(16);
		for (int i = 0; i < 256; i++) {
			if (i == 85) c.add(Field.run(GRASS, 0, 7, Field.SOLID, 10, 11));
			c.next();
		}
		Shell.Mesh m = new Shell().make(Field.EMPTY.with(16, 16, c), new Field[4], 0, null, 0, 9999, 0);
		assertEquals(6, m.quads());
		assertEquals(10, m.low);
		assertEquals(11, m.high);
	}

	private static Field on(long... runs) {
		Field.Columns c = new Field.Columns(16);
		for (int i = 0; i < 256; i++) {
			for (long r : runs) c.add(r);
			c.next();
		}
		Field f = Field.EMPTY;
		for (int i = 0; i < 16; i++) f = f.with((i & 3) << 4, (i >> 2) << 4, c);
		return f;
	}

	@Test
	void plantsHideNothingAndColourTheGroundFarAway() {
		Field f = on(Field.run(PLANT, 0, 7, Field.THIN, 70, 71), Field.run(GRASS, 0, 7, Field.SOLID, 0, 70));
		Shell.Mesh m = new Shell().make(f, new Field[4], 0, SKIN, 0, 9999, Shell.PLANTS);
		assertEquals(5, m.solid.length / Shell.INTS);
		assertEquals(2 * Field.N, m.thin.length / Shell.INTS);
		assertEquals(0, new Shell().make(f, new Field[4], 0, SKIN, 0, 9999, Shell.SHAPES).thin.length);
		assertEquals(70, f.height(3, 3, 0));
		Field.Columns q = new Coarser().quarter(f, 0, one(0x000000));
		assertEquals(1, q.start[1]);
		assertEquals(0x3f0000, Field.matter(q.runs[0]));
	}

	@Test
	void halfBlocksKeepTheirHeight() {
		long slab = Field.run(STONE, 0, 7, Field.SOLID, 70, 71) | Field.LOWER, beam = Field.run(STONE, 0, 7, Field.SOLID, 80, 81) | Field.RAISED;
		assertEquals(141, Field.top2(slab));
		assertEquals(161, Field.bottom2(beam));
		Field f = on(beam, slab, Field.run(GRASS, 0, 7, Field.SOLID, 0, 70)), g = Pack.unpack(Pack.pack(f));
		assertArrayEquals(f.runs, g.runs);
		Shell.Mesh m = new Shell().make(f, new Field[4], 0, null, 0, 9999, 0);
		int top = Integer.MIN_VALUE;
		for (int i = 0; i < m.solid.length; i += 3) top = Math.max(top, m.solid[i] >> 16);
		assertEquals(162, top);
	}

	@Test
	void partsOfTheMeshFaceTheirWay() {
		Shell.Mesh m = new Shell().make(Field.EMPTY.with(16, 16, hills(3)), new Field[4], 0, null, -64, 9999, 0);
		int q = 0;
		for (int i = 0; i < 6; i++) for (; q < m.ends[i]; q++) assertEquals(Shell.ORDER[i], m.solid[q * Shell.INTS + 1] >> 16 & 7);
		assertEquals(m.solid.length / Shell.INTS, q);
	}
}
