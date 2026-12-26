package dev.nitrogenium.film;

/** How H.264 (constrained baseline) writes down the sixteen numbers of a small block: tables 9-5 to 9-10 of the standard. */
final class Coefficients {
	private static final byte[][][] TOKEN_BITS = {
			{{1, 6, 8, 9, 10, 11, 13, 13, 13, 14, 14, 15, 15, 16, 16, 16, 16}, {0, 2, 6, 8, 9, 10, 11, 13, 13, 14, 14, 15, 15, 15, 16, 16, 16},
					{0, 0, 3, 7, 8, 9, 10, 11, 13, 13, 14, 14, 15, 15, 16, 16, 16}, {0, 0, 0, 5, 6, 7, 8, 9, 10, 11, 13, 14, 14, 15, 15, 16, 16}},
			{{2, 6, 6, 7, 8, 8, 9, 11, 11, 12, 12, 12, 13, 13, 13, 14, 14}, {0, 2, 5, 6, 6, 7, 8, 9, 11, 11, 12, 12, 13, 13, 14, 14, 14},
					{0, 0, 3, 6, 6, 7, 8, 9, 11, 11, 12, 12, 13, 13, 13, 14, 14}, {0, 0, 0, 4, 4, 5, 6, 6, 7, 9, 11, 11, 12, 13, 13, 13, 14}},
			{{4, 6, 6, 6, 7, 7, 7, 7, 8, 8, 9, 9, 9, 10, 10, 10, 10}, {0, 4, 5, 5, 5, 5, 6, 6, 7, 8, 8, 9, 9, 9, 10, 10, 10},
					{0, 0, 4, 5, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 10}, {0, 0, 0, 4, 4, 4, 4, 4, 5, 6, 7, 8, 8, 9, 10, 10, 10}}};
	private static final byte[][][] TOKEN = {
			{{1, 5, 7, 7, 7, 7, 15, 11, 8, 15, 11, 15, 11, 15, 11, 7, 4}, {0, 1, 4, 6, 6, 6, 6, 14, 10, 14, 10, 14, 10, 1, 14, 10, 6},
					{0, 0, 1, 5, 5, 5, 5, 5, 13, 9, 13, 9, 13, 9, 13, 9, 5}, {0, 0, 0, 3, 3, 4, 4, 4, 4, 4, 12, 12, 8, 12, 8, 12, 8}},
			{{3, 11, 7, 7, 7, 4, 7, 15, 11, 15, 11, 8, 15, 11, 7, 9, 7}, {0, 2, 7, 10, 6, 6, 6, 6, 14, 10, 14, 10, 14, 10, 11, 8, 6},
					{0, 0, 3, 9, 5, 5, 5, 5, 13, 9, 13, 9, 13, 9, 6, 10, 5}, {0, 0, 0, 5, 4, 6, 8, 4, 4, 4, 12, 8, 12, 12, 8, 1, 4}},
			{{15, 15, 11, 8, 15, 11, 9, 8, 15, 11, 15, 11, 8, 13, 9, 5, 1}, {0, 14, 15, 12, 10, 8, 14, 10, 14, 14, 10, 14, 10, 7, 12, 8, 4},
					{0, 0, 13, 14, 11, 9, 13, 9, 13, 10, 13, 9, 13, 9, 11, 7, 3}, {0, 0, 0, 12, 11, 10, 9, 8, 13, 12, 12, 12, 8, 12, 10, 6, 2}}};
	private static final byte[][] PAIR_BITS = {{2, 6, 6, 6, 6}, {0, 1, 6, 7, 8}, {0, 0, 3, 7, 8}, {0, 0, 0, 6, 7}}, PAIR = {{1, 7, 4, 3, 2}, {0, 1, 6, 3, 3}, {0, 0, 1, 2, 2}, {0, 0, 0, 5, 0}};
	private static final byte[][] ZEROS_BITS = {{1, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 9}, {3, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 6, 6, 6, 6}, {4, 3, 3, 3, 4, 4, 3, 3, 4, 5, 5, 6, 5, 6},
			{5, 3, 4, 4, 3, 3, 3, 4, 3, 4, 5, 5, 5}, {4, 4, 4, 3, 3, 3, 3, 3, 4, 5, 4, 5}, {6, 5, 3, 3, 3, 3, 3, 3, 4, 3, 6}, {6, 5, 3, 3, 3, 2, 3, 4, 3, 6}, {6, 4, 5, 3, 2, 2, 3, 3, 6},
			{6, 6, 4, 2, 2, 3, 2, 5}, {5, 5, 3, 2, 2, 2, 4}, {4, 4, 3, 3, 1, 3}, {4, 4, 2, 1, 3}, {3, 3, 1, 2}, {2, 2, 1}, {1, 1}};
	private static final byte[][] ZEROS = {{1, 3, 2, 3, 2, 3, 2, 3, 2, 3, 2, 3, 2, 3, 2, 1}, {7, 6, 5, 4, 3, 5, 4, 3, 2, 3, 2, 3, 2, 1, 0}, {5, 7, 6, 5, 4, 3, 4, 3, 2, 3, 2, 1, 1, 0},
			{3, 7, 5, 4, 6, 5, 4, 3, 3, 2, 2, 1, 0}, {5, 4, 3, 7, 6, 5, 4, 3, 2, 1, 1, 0}, {1, 1, 7, 6, 5, 4, 3, 2, 1, 1, 0}, {1, 1, 5, 4, 3, 3, 2, 1, 1, 0}, {1, 1, 1, 3, 3, 2, 2, 1, 0},
			{1, 0, 1, 3, 2, 1, 1, 1}, {1, 0, 1, 3, 2, 1, 1}, {0, 1, 1, 2, 1, 3}, {0, 1, 1, 1, 1}, {0, 1, 1, 1}, {0, 1, 1}, {0, 1}};
	private static final byte[][] PAIR_ZEROS_BITS = {{1, 2, 3, 3}, {1, 2, 2}, {1, 1}}, PAIR_ZEROS = {{1, 1, 1, 0}, {1, 1, 0}, {1, 0}};
	private static final byte[][] RUN_BITS = {{1, 1}, {1, 2, 2}, {2, 2, 2, 2}, {2, 2, 2, 3, 3}, {2, 2, 3, 3, 3, 3}, {2, 3, 3, 3, 3, 3, 3}, {3, 3, 3, 3, 3, 3, 3, 4, 5, 6, 7, 8, 9, 10, 11}};
	private static final byte[][] RUN = {{1, 0}, {1, 1, 0}, {3, 2, 1, 0}, {3, 2, 1, 1, 0}, {3, 2, 3, 2, 1, 0}, {3, 0, 1, 3, 2, 5, 4}, {7, 6, 5, 4, 3, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1}};

	private Coefficients() {
	}

	/**
	 * @param c     the numbers in the order of the zigzag
	 * @param most  how many there may be: 16, 15 or 4 (the averages of colour)
	 * @param near  how many the neighbours have, -1 for the averages of colour
	 * @return how many are not zero
	 */
	static int write(Bits to, int[] c, int at, int most, int near) {
		int total = 0, last = -1;
		for (int i = 0; i < most; i++) {
			if (c[at + i] != 0) {
				total++;
				last = i;
			}
		}
		int ones = 0;
		for (int i = last; i >= 0 && ones < 3; i--) {
			int v = c[at + i];
			if (v == 0) continue;
			if (v != 1 && v != -1) break;
			ones++;
		}
		if (near < 0) to.put(PAIR[ones][total], PAIR_BITS[ones][total]);
		else if (near >= 8) to.put(total == 0 ? 3 : total - 1 << 2 | ones, 6);
		else {
			int t = near < 2 ? 0 : near < 4 ? 1 : 2;
			to.put(TOKEN[t][ones][total], TOKEN_BITS[t][ones][total]);
		}
		if (total == 0) return 0;
		int length = total > 10 && ones < 3 ? 1 : 0, n = 0;
		for (int i = last; i >= 0; i--) {
			int v = c[at + i];
			if (v == 0) continue;
			if (n < ones) to.put(v < 0 ? 1 : 0, 1);
			else {
				int code = v > 0 ? 2 * v - 2 : -2 * v - 1;
				if (n == ones && ones < 3) code -= 2;
				level(to, code, length);
				if (length == 0) length = 1;
				if (Math.abs(v) > 3 << length - 1 && length < 6) length++;
			}
			n++;
		}
		int zeros = last + 1 - total;
		if (total < most) {
			if (near < 0) to.put(PAIR_ZEROS[total - 1][zeros], PAIR_ZEROS_BITS[total - 1][zeros]);
			else to.put(ZEROS[total - 1][zeros], ZEROS_BITS[total - 1][zeros]);
		}
		for (int i = last; i > 0 && zeros > 0; ) {
			int j = i - 1;
			while (j >= 0 && c[at + j] == 0) j--;
			if (j < 0) break;
			int run = i - j - 1, k = Math.min(zeros, 7) - 1;
			to.put(RUN[k][run], RUN_BITS[k][run]);
			zeros -= run;
			i = j;
		}
		return total;
	}

	private static void level(Bits to, int code, int length) {
		if (length == 0) {
			if (code < 14) {
				to.put(1, code + 1);
				return;
			}
			if (code < 30) {
				to.put(1, 15);
				to.put(code - 14, 4);
				return;
			}
			code -= 15;
		} else if (code < 15 << length) {
			to.put(1, (code >> length) + 1);
			to.put(code & (1 << length) - 1, length);
			return;
		}
		// far out: longer and longer
		code -= 15 << length;
		int prefix = 15;
		while (code >= 1 << prefix - 3) {
			code -= 1 << prefix - 3;
			prefix++;
		}
		to.put(1, prefix + 1);
		to.put(code, prefix - 3);
	}
}
