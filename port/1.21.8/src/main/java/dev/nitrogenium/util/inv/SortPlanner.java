package dev.nitrogenium.util.inv;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Plans a container sort as a list of plain left clicks (pick up / put down), simulated on a model
 * of the slots, so the clicks can be sent a few per tick instead of all at once. Pure arithmetic,
 * no game classes: each slot is a kind (0 = empty; same kind = same item and components), a count
 * and the kind's stack limit.
 * <p>
 * Click model (vanilla's left click): empty cursor picks the whole stack up; a full cursor on an
 * empty slot puts it all down; on the same kind it tops the slot up to the limit and keeps the
 * rest; on another kind it swaps.
 * <ol>
 *   <li>Merge: partial stacks of one kind are combined, front to back.</li>
 *   <li>Order: kinds by {@code rank}, larger stacks first; selection sort, each move at most three
 *       clicks, and the cursor is empty after every move.</li>
 * </ol>
 */
public final class SortPlanner {
	/** One planned click: the region index and the count that slot must hold just before it. */
	public record Click(int index, int expectedKind, int expectedCount) {
	}

	private final int[] kind, count, max;
	private final int[] rank;
	private int cursorKind, cursorCount;
	private final List<Click> clicks = new ArrayList<>();

	/**
	 * @param kind  per slot, 0 = empty
	 * @param count per slot
	 * @param max   per kind (indexed by kind), at least 1
	 * @param rank  per kind (indexed by kind): sort position of the kind
	 */
	public SortPlanner(int[] kind, int[] count, int[] max, int[] rank) {
		this.kind = kind.clone();
		this.count = count.clone();
		this.max = max;
		this.rank = rank;
	}

	public List<Click> plan() {
		merge();
		order();
		return clicks;
	}

	/** Model state after the planned clicks (for tests). */
	int[] kinds() {
		return kind;
	}

	int[] counts() {
		return count;
	}

	private void click(int i) {
		clicks.add(new Click(i, kind[i], count[i]));
		if (cursorKind == 0) {
			if (kind[i] == 0) return;
			cursorKind = kind[i];
			cursorCount = count[i];
			kind[i] = 0;
			count[i] = 0;
		} else if (kind[i] == 0) {
			kind[i] = cursorKind;
			count[i] = cursorCount;
			cursorKind = 0;
			cursorCount = 0;
		} else if (kind[i] == cursorKind) {
			int move = Math.min(cursorCount, max[kind[i]] - count[i]);
			count[i] += move;
			cursorCount -= move;
			if (cursorCount == 0) cursorKind = 0;
		} else {
			int k = kind[i], c = count[i];
			kind[i] = cursorKind;
			count[i] = cursorCount;
			cursorKind = k;
			cursorCount = c;
		}
	}

	private void merge() {
		for (int i = 0; i < kind.length; i++) {
			if (kind[i] == 0 || max[kind[i]] <= 1) continue;
			for (int j = i + 1; j < kind.length && count[i] < max[kind[i]]; j++) {
				if (kind[j] != kind[i]) continue;
				click(j);
				click(i);
				if (cursorKind != 0) click(j);
			}
		}
	}

	private void order() {
		int n = kind.length;
		Integer[] idx = new Integer[n];
		for (int i = 0; i < n; i++) idx[i] = i;
		// wanted sequence: non-empty slots by rank, then larger stacks first; empties last
		Arrays.sort(idx, (a, b) -> {
			if (kind[a] == 0 || kind[b] == 0) return Boolean.compare(kind[a] == 0, kind[b] == 0);
			int c = Integer.compare(rank[kind[a]], rank[kind[b]]);
			return c != 0 ? c : Integer.compare(count[b], count[a]);
		});
		int[] wantKind = new int[n], wantCount = new int[n];
		for (int k = 0; k < n; k++) {
			wantKind[k] = kind[idx[k]];
			wantCount[k] = count[idx[k]];
		}
		for (int k = 0; k < n; k++) {
			if (wantKind[k] == 0) break;
			if (kind[k] == wantKind[k] && count[k] == wantCount[k]) continue;
			int from = -1;
			for (int p = k + 1; p < n; p++) {
				if (kind[p] == wantKind[k] && count[p] == wantCount[k]) {
					from = p;
					break;
				}
			}
			if (from < 0) continue;
			click(from);
			click(k);
			if (cursorKind != 0) click(from);
		}
	}
}
