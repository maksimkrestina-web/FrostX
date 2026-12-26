package dev.nitrogenium.film;

import java.util.Arrays;

/** Bits one after another, with the numbers of variable length H.264 is made of. */
final class Bits {
	private byte[] out = new byte[1 << 16];
	private int size;
	private long hold;
	private int held;

	void clear() {
		size = 0;
		hold = 0;
		held = 0;
	}

	void put(int value, int bits) {
		hold = hold << bits | value & (1L << bits) - 1;
		held += bits;
		if (held < 32) return;
		if (size + 8 > out.length) out = Arrays.copyOf(out, out.length * 2);
		while (held >= 8) {
			held -= 8;
			out[size++] = (byte) (hold >>> held);
		}
	}

	void ue(int v) {
		int n = 32 - Integer.numberOfLeadingZeros(v + 1);
		if (n > 1) put(0, n - 1);
		put(v + 1, n);
	}

	void se(int v) {
		ue(v > 0 ? 2 * v - 1 : -2 * v);
	}

	/** The bit that ends a unit, and the rest of its last byte. */
	void end() {
		put(1, 1);
		if ((held & 7) != 0) put(0, 8 - (held & 7));
		if (size + 8 > out.length) out = Arrays.copyOf(out, out.length * 2);
		while (held > 0) {
			held -= 8;
			out[size++] = (byte) (hold >>> held);
		}
	}

	/** As a unit with its first byte; three zeros in a row would look like the start of another one. */
	byte[] unit(int head) {
		byte[] to = new byte[size + size / 2 + 8];
		int n = 0, zeros = 0;
		to[n++] = (byte) head;
		for (int i = 0; i < size; i++) {
			int b = out[i] & 255;
			if (zeros == 2 && b < 4) {
				to[n++] = 3;
				zeros = 0;
			}
			to[n++] = (byte) b;
			zeros = b == 0 ? zeros + 1 : 0;
		}
		return Arrays.copyOf(to, n);
	}
}
