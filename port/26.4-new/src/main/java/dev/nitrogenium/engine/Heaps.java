package dev.nitrogenium.engine;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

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
		GpuBuffer buffer;
		Ranges ranges;
		/** OpenGL only, for shadow maps; 0 until one is drawn. */
		private int vao;
	}

	final Format format;
	/** Quads of the first buffer; the following ones are bigger. */
	private final int first, most;
	private final Painter painter;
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
		h.buffer = painter.gpu.device.createBuffer(() -> "Nitrogenium blocks", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, (long) quads * format.quad);
		h.ranges = new Ranges(quads);
		return h;
	}

	/** The index buffer is another one. */
	void rebind() {
		for (Heap h : list) if (h != null) forget(h);
	}

	/** Binds a vertex array for this heap, for drawing without the game's help. OpenGL only. */
	void bind(int heap) {
		Heap h = list.get(heap);
		if (h.vao != 0) {
			GL30.glBindVertexArray(h.vao);
			return;
		}
		h.vao = GL30.glGenVertexArrays();
		GL30.glBindVertexArray(h.vao);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, Gpu.name(h.buffer));
		format.attributes();
		if (painter.gpu.indirect) {
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, Gpu.name(painter.regions));
			GL20.glEnableVertexAttribArray(REGION);
			GL30.glVertexAttribIPointer(REGION, 4, GL11.GL_INT, 16, 0L);
			GL33.glVertexAttribDivisor(REGION, 1);
		}
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, Gpu.name(sorted ? painter.sortedIndices : painter.quadIndices));
	}

	private static void forget(Heap h) {
		if (h.vao != 0) GL30.glDeleteVertexArrays(h.vao);
		h.vao = 0;
	}

	private static void shut(Heap h) {
		forget(h);
		h.buffer.close();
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
