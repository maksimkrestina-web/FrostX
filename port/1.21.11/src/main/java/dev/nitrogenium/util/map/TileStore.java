package dev.nitrogenium.util.map;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Explored map of one dimension: 16×16 column samples per chunk, kept least-recently-used up to a
 * fixed number of chunks, plus the shaded colours of each chunk cached until the chunk or one of the
 * two neighbours its shading reads (north, west) changes. Pure data, no world access, client thread.
 */
final class TileStore {
	static final int KNOWN = 2;

	static final class Tile {
		final int cx, cz;
		int[] height = new int[256];
		int[] rgb = new int[256];
		/** Per column: {@link MapPainter#WATER}, {@link #KNOWN}. */
		byte[] flags = new byte[256];
		final int[] argb = new int[256];
		/** Bumped whenever the samples change. */
		int version;
		/** Versions of this tile and its north and west neighbours when {@link #argb} was shaded. */
		long shadedStamp = Long.MIN_VALUE;
		long sampledAt;
		int sampledY;
		/** Has to be painted again; is being painted. */
		boolean dirty, waiting;

		Tile(int cx, int cz) {
			this.cx = cx;
			this.cz = cz;
		}
	}

	private final int capacity;
	private final LinkedHashMap<Long, Tile> tiles;
	/** Bumped on every change, so a consumer can tell cheaply whether anything needs redrawing. */
	int revision;

	TileStore(int capacity) {
		this.capacity = capacity;
		this.tiles = new LinkedHashMap<>(Math.min(capacity, 1024), 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<Long, Tile> eldest) {
				return size() > TileStore.this.capacity;
			}
		};
	}

	static long key(int cx, int cz) {
		return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
	}

	Tile get(int cx, int cz) {
		return tiles.get(key(cx, cz));
	}

	Tile getOrCreate(int cx, int cz) {
		long k = key(cx, cz);
		Tile t = tiles.get(k);
		if (t == null) {
			t = new Tile(cx, cz);
			tiles.put(k, t);
		}
		return t;
	}

	int size() {
		return tiles.size();
	}

	void markDirty(int cx, int cz) {
		Tile t = tiles.get(key(cx, cz));
		if (t != null) t.dirty = true;
	}

	void allDirty() {
		for (Tile t : tiles.values()) t.dirty = true;
	}

	/** Called after a tile's samples were rewritten. */
	void changed(Tile t) {
		t.version++;
		t.dirty = false;
		revision++;
	}

	/** The tile's shaded ARGB (0 = unknown column), re-shaded only when it or a neighbour changed. */
	int[] shaded(Tile t) {
		Tile north = tiles.get(key(t.cx, t.cz - 1));
		Tile west = tiles.get(key(t.cx - 1, t.cz));
		long stamp = ((long) t.version << 40) ^ ((long) (north == null ? -1 : north.version) << 20) ^ (west == null ? -1 : west.version);
		if (stamp == t.shadedStamp) return t.argb;
		t.shadedStamp = stamp;
		for (int row = 0; row < 16; row++) {
			for (int col = 0; col < 16; col++) {
				int i = row * 16 + col;
				if ((t.flags[i] & KNOWN) == 0) {
					t.argb[i] = 0;
					continue;
				}
				int n = MapPainter.NONE, w = MapPainter.NONE;
				boolean nLand = false, wLand = false;
				if (row > 0) {
					if ((t.flags[i - 16] & KNOWN) != 0) {
						n = t.height[i - 16];
						nLand = (t.flags[i - 16] & MapPainter.WATER) == 0;
					}
				} else if (north != null && (north.flags[240 + col] & KNOWN) != 0) {
					n = north.height[240 + col];
					nLand = (north.flags[240 + col] & MapPainter.WATER) == 0;
				}
				if (col > 0) {
					if ((t.flags[i - 1] & KNOWN) != 0) {
						w = t.height[i - 1];
						wLand = (t.flags[i - 1] & MapPainter.WATER) == 0;
					}
				} else if (west != null && (west.flags[i + 15] & KNOWN) != 0) {
					w = west.height[i + 15];
					wLand = (west.flags[i + 15] & MapPainter.WATER) == 0;
				}
				t.argb[i] = MapPainter.shade(t.rgb[i], t.height[i], (t.flags[i] & MapPainter.WATER) != 0, n, w, nLand, wLand);
			}
		}
		return t.argb;
	}

	/** Height of a known column, or {@link MapPainter#NONE}. */
	int heightAt(int wx, int wz) {
		Tile t = tiles.get(key(wx >> 4, wz >> 4));
		if (t == null) return MapPainter.NONE;
		int i = (wz & 15) * 16 + (wx & 15);
		return (t.flags[i] & KNOWN) != 0 ? t.height[i] : MapPainter.NONE;
	}

	/**
	 * Copies the shaded colours of the area [x0, x0+w) × [z0, z0+h) (world blocks) into
	 * {@code dst} (row-major, {@code w} wide). Unknown columns become 0. Returns the number of
	 * chunks found.
	 */
	int compose(int[] dst, int x0, int z0, int w, int h) {
		java.util.Arrays.fill(dst, 0, w * h, 0);
		int found = 0;
		int cx0 = x0 >> 4, cx1 = (x0 + w - 1) >> 4, cz0 = z0 >> 4, cz1 = (z0 + h - 1) >> 4;
		for (int cz = cz0; cz <= cz1; cz++) {
			for (int cx = cx0; cx <= cx1; cx++) {
				Tile t = tiles.get(key(cx, cz));
				if (t == null) continue;
				found++;
				int[] argb = shaded(t);
				int bx = cx << 4, bz = cz << 4;
				int xs = Math.max(x0, bx), xe = Math.min(x0 + w, bx + 16);
				int zs = Math.max(z0, bz), ze = Math.min(z0 + h, bz + 16);
				for (int z = zs; z < ze; z++) {
					System.arraycopy(argb, (z - bz) * 16 + (xs - bx), dst, (z - z0) * w + (xs - x0), xe - xs);
				}
			}
		}
		return found;
	}

	/** The heights of the same area, {@link MapPainter#NONE} where nothing is known. */
	void heights(int[] dst, int x0, int z0, int w, int h) {
		java.util.Arrays.fill(dst, 0, w * h, MapPainter.NONE);
		for (int cz = z0 >> 4; cz <= z0 + h - 1 >> 4; cz++) {
			for (int cx = x0 >> 4; cx <= x0 + w - 1 >> 4; cx++) {
				Tile t = tiles.get(key(cx, cz));
				if (t == null) continue;
				int bx = cx << 4, bz = cz << 4;
				for (int z = Math.max(z0, bz); z < Math.min(z0 + h, bz + 16); z++) {
					for (int x = Math.max(x0, bx); x < Math.min(x0 + w, bx + 16); x++) {
						int i = (z - bz) * 16 + x - bx;
						if ((t.flags[i] & KNOWN) != 0) dst[(z - z0) * w + x - x0] = t.height[i];
					}
				}
			}
		}
	}
}
