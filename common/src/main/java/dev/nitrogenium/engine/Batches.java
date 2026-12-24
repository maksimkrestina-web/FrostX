package dev.nitrogenium.engine;

import java.util.Arrays;

/** Ranges of a layer's command list that one call draws. */
final class Batches {
	int n;
	/** Heap, first command, number of commands, region (-1: many, each command says which). */
	int[] heap = new int[64], from = new int[64], count = new int[64], region = new int[64];

	void clear() {
		n = 0;
	}

	void add(int heap, int from, int count, int region) {
		if (n == this.heap.length) {
			int m = n * 2;
			this.heap = Arrays.copyOf(this.heap, m);
			this.from = Arrays.copyOf(this.from, m);
			this.count = Arrays.copyOf(this.count, m);
			this.region = Arrays.copyOf(this.region, m);
		}
		this.heap[n] = heap;
		this.from[n] = from;
		this.count[n] = count;
		this.region[n++] = region;
	}
}
