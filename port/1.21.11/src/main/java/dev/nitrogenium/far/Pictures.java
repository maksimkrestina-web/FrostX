package dev.nitrogenium.far;

import dev.nitrogenium.gfx.Pic;
import dev.nitrogenium.mesh.Swatch;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * The pictures of all blocks in one texture, 128 by 128 places with 16 by 16 points each. Place 0 is empty. The smaller
 * versions of each are the ones the game has of the block's textures.
 */
final class Pictures {
	static final int ROW = 128, PLACES = ROW * ROW, MIPS = Swatch.MIPS;
	private static final int SIZE = Swatch.SIZE;

	private static final ArrayDeque<Swatch> NEW = new ArrayDeque<>();
	private static Pic picture;
	private static ByteBuffer bytes;

	private Pictures() {
	}

	/** Goes to the texture when it is needed next. */
	static void add(Swatch s) {
		if (s.number == 0) NEW.clear();
		NEW.add(s);
	}

	/** Render thread, outside a pass. */
	static Pic view() {
		if (picture == null) {
			picture = Pic.color("far pictures", ROW * SIZE, ROW * SIZE, MIPS);
			bytes = MemoryUtil.memAlloc(SIZE * SIZE * 4);
		}
		for (Swatch s; (s = NEW.poll()) != null; ) {
			for (int v = 0; v < Swatch.VIEWS; v++) {
				int n = 1 + s.number * Swatch.VIEWS + v;
				if (n < PLACES) upload(n % ROW, n / ROW, s.pictures[v]);
			}
			s.pictures = null;
		}
		return picture;
	}

	private static void upload(int x, int y, int[][] mips) {
		for (int mip = 0, size = SIZE; mip < MIPS; mip++, size >>= 1) {
			int[] p = mips[mip];
			bytes.clear();
			for (int i = 0; i < size * size; i++) bytes.put((byte) (p[i] >> 16)).put((byte) (p[i] >> 8)).put((byte) p[i]).put((byte) (p[i] >>> 24));
			bytes.flip();
			picture.write(bytes, mip, x * size, y * size, size, size);
		}
	}
}
