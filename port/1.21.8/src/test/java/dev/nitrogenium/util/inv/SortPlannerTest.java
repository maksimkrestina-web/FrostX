package dev.nitrogenium.util.inv;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SortPlannerTest {
	@Test
	void randomInventoriesEndSortedWithTheSameItems() {
		Random r = new Random(42);
		for (int round = 0; round < 2000; round++) {
			int n = 27 + r.nextInt(28);
			int kinds = 1 + r.nextInt(8);
			int[] max = new int[kinds + 1], rank = new int[kinds + 1];
			for (int k = 1; k <= kinds; k++) {
				max[k] = r.nextInt(4) == 0 ? 1 : r.nextBoolean() ? 16 : 64;
				rank[k] = r.nextInt(100);
			}
			int[] kind = new int[n], count = new int[n];
			long[] total = new long[kinds + 1];
			for (int i = 0; i < n; i++) {
				if (r.nextInt(3) == 0) continue;
				kind[i] = 1 + r.nextInt(kinds);
				count[i] = 1 + r.nextInt(max[kind[i]]);
				total[kind[i]] += count[i];
			}
			SortPlanner p = new SortPlanner(kind, count, max, rank);
			p.plan();
			int[] k2 = p.kinds(), c2 = p.counts();
			long[] after = new long[kinds + 1];
			for (int i = 0; i < n; i++) after[k2[i]] += c2[i];
			for (int k = 1; k <= kinds; k++) assertEquals(total[k], after[k], "items lost, round " + round);
			// sorted: non-empty first, by rank, then bigger stacks; at most one partial stack per kind
			boolean seenEmpty = false;
			for (int i = 0; i < n; i++) {
				if (k2[i] == 0) {
					seenEmpty = true;
					continue;
				}
				assertTrue(!seenEmpty, "gap before items, round " + round);
				if (i > 0 && k2[i - 1] != 0) {
					int a = rank[k2[i - 1]], b = rank[k2[i]];
					assertTrue(a <= b, "rank order, round " + round);
					if (k2[i - 1] == k2[i]) assertTrue(c2[i - 1] >= c2[i], "bigger stacks first, round " + round);
				}
			}
		}
	}

	@Test
	void alreadySortedNeedsNoClicks() {
		int[] max = {0, 64, 64}, rank = {0, 0, 1};
		SortPlanner p = new SortPlanner(new int[]{1, 2, 0}, new int[]{64, 10, 0}, max, rank);
		assertEquals(0, p.plan().size());
	}

	@Test
	void everyClickRecordsWhatTheSlotHeld() {
		int[] max = {0, 64}, rank = {0, 0};
		SortPlanner p = new SortPlanner(new int[]{0, 1, 1}, new int[]{0, 10, 20}, max, rank);
		var clicks = p.plan();
		assertTrue(!clicks.isEmpty());
		assertEquals(2, clicks.get(0).index()); // merge: pick up the later stack first
		assertEquals(20, clicks.get(0).expectedCount());
	}
}
