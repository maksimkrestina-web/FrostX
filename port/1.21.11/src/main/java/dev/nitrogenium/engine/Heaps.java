package dev.nitrogenium.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.GL44;

import java.util.ArrayList;
import java.util.List;

/**
 * The buffers that hold the vertices of one format. They are never moved: when the last one is full another is added,
 * and one that is empty is given back. Sections of the same region stay in the same buffer if they can.
 */
final class Heaps {
	/** Places of the vertex attributes in the engine's shaders. */
	static final int POSITION = 0, TINT = 1, TEXTURE = 2, MORE = 3, REGION = 4;

	static final class Heap {
		int buffer, vao;
		Ranges ranges;
	}

	final Format format;
	/** Quads of the first buffer; the following ones are bigger. */
	private final int first, most;
	private final Painter painter;
	/** The indices drawn with: quads in order, or the ranges of the sorted ones. */
	private final boolean sorted;
	final List<Heap> list = new ArrayList<>();

	Heaps(Painter painter, Format format, boolean sorted, int first, int most) {
		this.painter = painter;
		this.format = format;
		this.sorted = sorted;
		this.first = first;
		this.most = most;
	}

	/** Heap in the high half, range in the low one. {@code near}: the heap to try first. */
	long take(int quads, int near) {
		if (near >= 0 && near < list.size()) {
			long r = from(near, quads);
			if (r != 0) return r;
		}
		for (int i = 0; i < list.size(); i++) {
			long r = i == near ? 0 : from(i, quads);
			if (r != 0) return r;
		}
		int i = 0;
		while (i < list.size() && list.get(i) != null) i++;
		if (i > 250) throw new IllegalStateException("too many buffers");
		long size = Math.min(most, (long) first << Math.min(i, 8));
		Heap h = open((int) Math.max(size, quads));
		if (i < list.size()) list.set(i, h);
		else list.add(h);
		return from(i, quads);
	}

	private long from(int i, int quads) {
		Heap h = list.get(i);
		if (h == null) return 0;
		int r = h.ranges.take(quads);
		return r == 0 ? 0 : (long) i << 32 | r;
	}

	void give(int heap, int range) {
		Heap h = list.get(heap);
		h.ranges.give(range);
		if (heap > 0 && h.ranges.free() == h.ranges.capacity()) {
			shut(h);
			list.set(heap, null);
		}
	}

	private Heap open(int quads) {
		Heap h = new Heap();
		h.buffer = GL15.glGenBuffers();
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, h.buffer);
		long bytes = (long) quads * format.quad;
		while (GL11.glGetError() != GL11.GL_NO_ERROR) {
			// not ours
		}
		if (painter.gpu.mapped) GL44.glBufferStorage(GL15.GL_ARRAY_BUFFER, bytes, GL44.GL_DYNAMIC_STORAGE_BIT);
		else GL15.glBufferData(GL15.GL_ARRAY_BUFFER, bytes, GL15.GL_DYNAMIC_DRAW);
		int error = GL11.glGetError();
		if (error != GL11.GL_NO_ERROR) {
			GL15.glDeleteBuffers(h.buffer);
			throw new IllegalStateException("no buffer of " + (bytes >> 20) + " MB: error " + error);
		}
		h.ranges = new Ranges(quads);
		vao(h);
		return h;
	}

	private void vao(Heap h) {
		h.vao = GL30.glGenVertexArrays();
		GL30.glBindVertexArray(h.vao);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, h.buffer);
		format.attributes();
		if (painter.gpu.indirect) {
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, painter.regions);
			GL20.glEnableVertexAttribArray(REGION);
			GL30.glVertexAttribIPointer(REGION, 4, GL11.GL_INT, 16, 0L);
			GL33.glVertexAttribDivisor(REGION, 1);
		}
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, sorted ? painter.sortedIndices : painter.quadIndices);
		painter.rest();
	}

	/** The index buffer is another one. */
	void rebind() {
		for (Heap h : list) {
			if (h == null) continue;
			GL30.glBindVertexArray(h.vao);
			GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, sorted ? painter.sortedIndices : painter.quadIndices);
		}
		painter.rest();
	}

	private static void shut(Heap h) {
		GL30.glDeleteVertexArrays(h.vao);
		GL15.glDeleteBuffers(h.buffer);
	}

	void close() {
		for (Heap h : list) if (h != null) shut(h);
		list.clear();
	}

	/** Bytes of all buffers, and of them in use. */
	long[] bytes() {
		long all = 0, used = 0;
		for (Heap h : list) {
			if (h == null) continue;
			all += (long) h.ranges.capacity() * format.quad;
			used += (long) (h.ranges.capacity() - h.ranges.free()) * format.quad;
		}
		return new long[]{all, used};
	}
}
