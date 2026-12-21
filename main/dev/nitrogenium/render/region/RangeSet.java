package dev.nitrogenium.render.region;

/**
 * A set of half-open integer ranges [start, end), kept sorted, never overlapping or touching.
 * Used by {@link RegionArena} for freed space that still holds old geometry. Not thread-safe.
 */
final class RangeSet {
	private int[] start = new int[8], end = new int[8];
	private int count;

	int size() {
		return count;
	}

	boolean isEmpty() {
		return count == 0;
	}

	void clear() {
		count = 0;
	}

	int start(int i) {
		return start[i];
	}

	int end(int i) {
		return end[i];
	}

	/** Adds [s, e), merging with every range it overlaps or touches. */
	void add(int s, int e) {
		if (s >= e) return;
		int i = 0;
		while (i < count && end[i] < s) i++;
		int j = i;
		while (j < count && start[j] <= e) {
			s = Math.min(s, start[j]);
			e = Math.max(e, end[j]);
			j++;
		}
		int merged = j - i;
		if (merged == 0) {
			ensure(count + 1);
			System.arraycopy(start, i, start, i + 1, count - i);
			System.arraycopy(end, i, end, i + 1, count - i);
			count++;
		} else if (merged > 1) {
			System.arraycopy(start, j, start, i + 1, count - j);
			System.arraycopy(end, j, end, i + 1, count - j);
			count -= merged - 1;
		}
		start[i] = s;
		end[i] = e;
	}

	/** Removes [s, e) from the set (ranges are trimmed or split). */
	void remove(int s, int e) {
		if (s >= e) return;
		for (int i = 0; i < count; i++) {
			int a = start[i], b = end[i];
			if (a >= e) break;
			if (b <= s) continue;
			if (a < s && b > e) {
				ensure(count + 1);
				System.arraycopy(start, i + 1, start, i + 2, count - i - 1);
				System.arraycopy(end, i + 1, end, i + 2, count - i - 1);
				end[i] = s;
				start[i + 1] = e;
				end[i + 1] = b;
				count++;
				return;
			}
			if (a < s) {
				end[i] = s;
			} else if (b > e) {
				start[i] = e;
			} else {
				System.arraycopy(start, i + 1, start, i, count - i - 1);
				System.arraycopy(end, i + 1, end, i, count - i - 1);
				count--;
				i--;
			}
		}
	}

	/** Whether any range overlaps [s, e). */
	boolean intersects(int s, int e) {
		if (s >= e) return false;
		for (int i = 0; i < count; i++) {
			if (start[i] >= e) return false;
			if (end[i] > s) return true;
		}
		return false;
	}

	/** Shortens the last range to [start, newEnd), or drops it when that is empty. */
	void trimLast(int newEnd) {
		int i = count - 1;
		if (newEnd <= start[i]) count--;
		else end[i] = newEnd;
	}

	private void ensure(int n) {
		if (n > start.length) {
			int len = Math.max(n, start.length * 2);
			start = java.util.Arrays.copyOf(start, len);
			end = java.util.Arrays.copyOf(end, len);
		}
	}
}
