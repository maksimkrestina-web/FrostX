package dev.nitrogenium.engine;

import java.util.Arrays;

/**
 * Hands out ranges of a buffer. Free ranges lie in lists by size (powers of two, each cut into 16 steps); a bit per list
 * says whether it is empty, so taking and giving back a range costs a few instructions whatever the buffer looks like.
 * Free neighbours are joined at once.
 */
public final class Ranges {
	private static final int STEP_BITS = 4, STEPS = 1 << STEP_BITS;

	private int capacity;
	private int free;
	private int[] at = new int[256], size = new int[256];
	/** Neighbours in the buffer. */
	private int[] left = new int[256], right = new int[256];
	/** Neighbours in the list of free ranges; {@code before} is -1 for the first one, -2 for a range in use. */
	private int[] before = new int[256], after = new int[256];
	private final int[] heads = new int[32 * STEPS];
	private int classes;
	private final int[] steps = new int[32];
	private int unused = 0, records = 1;
	private int last;

	/** {@code capacity} units, all free. */
	public Ranges(int capacity) {
		this.capacity = capacity;
		last = record(0, capacity);
		list(last);
		free = capacity;
	}

	public int capacity() {
		return capacity;
	}

	public int free() {
		return free;
	}

	/** First unit of a range. */
	public int at(int range) {
		return at[range];
	}

	public int size(int range) {
		return size[range];
	}

	/** A range of {@code n} units, or 0 if there is none. */
	public int take(int n) {
		if (n <= 0 || n > free) return 0;
		int range = find(n);
		if (range == 0) return 0;
		unlist(range);
		int rest = size[range] - n;
		if (rest > 0) {
			size[range] = n;
			int r = record(at[range] + n, rest);
			int next = right[range];
			left[r] = range;
			right[r] = next;
			right[range] = r;
			if (next != 0) left[next] = r;
			else last = r;
			list(r);
		}
		free -= n;
		return range;
	}

	public void give(int range) {
		if (range <= 0 || before[range] != -2) throw new IllegalStateException("range " + range + " is not in use");
		free += size[range];
		int l = left[range], r = right[range];
		if (l != 0 && before[l] != -2) {
			unlist(l);
			size[l] += size[range];
			drop(range, l);
			range = l;
			r = right[range];
		}
		if (r != 0 && before[r] != -2) {
			unlist(r);
			size[range] += size[r];
			drop(r, range);
		}
		list(range);
	}

	/** More room at the end. */
	public void grow(int to) {
		int more = to - capacity;
		if (more <= 0) return;
		int r = record(capacity, more);
		left[r] = last;
		right[last] = r;
		last = r;
		capacity = to;
		give(r);
	}

	/** Free ranges, for the statistics. */
	public int pieces() {
		int n = 0;
		for (int h : heads) for (int i = h; i != 0; i = after[i]) n++;
		return n;
	}

	/** Takes {@code gone} out of the chain; its units belong to {@code to}, the one on its left. */
	private void drop(int gone, int to) {
		int next = right[gone];
		right[to] = next;
		if (next != 0) left[next] = to;
		else last = to;
		after[gone] = unused;
		before[gone] = -3;
		unused = gone;
	}

	private int record(int from, int n) {
		int r = unused;
		if (r != 0) {
			unused = after[r];
		} else {
			r = records++;
			if (r == at.length) {
				int m = r * 2;
				at = Arrays.copyOf(at, m);
				size = Arrays.copyOf(size, m);
				left = Arrays.copyOf(left, m);
				right = Arrays.copyOf(right, m);
				before = Arrays.copyOf(before, m);
				after = Arrays.copyOf(after, m);
			}
		}
		at[r] = from;
		size[r] = n;
		left[r] = right[r] = 0;
		before[r] = -2;
		return r;
	}

	private static int bucket(int n) {
		int c = 31 - Integer.numberOfLeadingZeros(n);
		return c < STEP_BITS ? n : (c - STEP_BITS + 1) * STEPS + (n >>> c - STEP_BITS) - STEPS;
	}

	private void list(int r) {
		int b = bucket(size[r]), head = heads[b];
		before[r] = -1;
		after[r] = head;
		if (head != 0) before[head] = r;
		heads[b] = r;
		classes |= 1 << (b >> STEP_BITS);
		steps[b >> STEP_BITS] |= 1 << (b & STEPS - 1);
	}

	private void unlist(int r) {
		int b = bucket(size[r]), p = before[r], n = after[r];
		if (n != 0) before[n] = p;
		if (p > 0) {
			after[p] = n;
		} else {
			heads[b] = n;
			if (n == 0) {
				int c = b >> STEP_BITS;
				steps[c] &= ~(1 << (b & STEPS - 1));
				if (steps[c] == 0) classes &= ~(1 << c);
			}
		}
		before[r] = -2;
	}

	private int find(int n) {
		int b = bucket(n);
		// the list of its own size may hold a slightly smaller one: look at a few before going one up
		int tries = 4;
		for (int r = heads[b]; r != 0 && tries-- > 0; r = after[r]) if (size[r] >= n) return r;
		b++;
		int c = b >> STEP_BITS;
		if (c >= 32) return 0;
		int s = steps[c] & -1 << (b & STEPS - 1);
		if (s == 0) {
			int m = c == 31 ? 0 : classes & -1 << c + 1;
			if (m == 0) return 0;
			c = Integer.numberOfTrailingZeros(m);
			s = steps[c];
		}
		return heads[c << STEP_BITS | Integer.numberOfTrailingZeros(s)];
	}
}
