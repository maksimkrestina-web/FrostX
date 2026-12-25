package dev.nitrogenium.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Everything of the engine that lies on the GPU besides the vertices, and the draw calls. Leaves the vertex array, the
 * array, copy and indirect buffer bindings changed; the caller knows what the game expects.
 */
final class Painter {
	/** Quads with an order of their own start after this many in their plain order (what one section can have, and more). */
	static final int PLAIN = 32768;

	final Gpu gpu;
	final Stream stream;
	/** Indices of {@link Layer#MOST} quads, 16 bits; and of sorted ones, 32 bits, the plain order first. */
	final int quadIndices;
	int sortedIndices;
	Ranges sortedRanges;
	/** Origin of every region in blocks. */
	final int regions;
	private final Commands commands;
	/** Bound when the engine is not drawing: whoever binds an index buffer then does not change one of ours. */
	private final int spare = GL30.glGenVertexArrays();
	/** Called when {@link #sortedIndices} is another buffer. */
	Runnable moved = () -> {
	};
	/** Every command by itself. Translators from OpenGL to a phone's OpenGL ES take lists of commands apart in costly ways. */
	boolean single;
	/** Calls of the last frame. */
	int calls;

	Painter(Gpu gpu, Grid grid, long streamBytes) {
		this.gpu = gpu;
		stream = new Stream(gpu, streamBytes);
		quadIndices = GL15.glGenBuffers();
		long bytes = Layer.MOST * 12L, p = MemoryUtil.nmemAllocChecked(PLAIN * 24L);
		for (int q = 0; q < Layer.MOST; q++) {
			int v = q * 4;
			long a = p + q * 12L;
			MemoryUtil.memPutInt(a, v | v + 1 << 16);
			MemoryUtil.memPutInt(a + 4, v + 2 | v + 2 << 16);
			MemoryUtil.memPutInt(a + 8, v + 3 | v << 16);
		}
		rest();
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, quadIndices);
		GL15.nglBufferData(GL31.GL_COPY_WRITE_BUFFER, bytes, p, GL15.GL_STATIC_DRAW);
		for (int q = 0; q < PLAIN; q++) quad(p + q * 24L, q);
		sortedIndices = GL15.glGenBuffers();
		sortedRanges = new Ranges(PLAIN * 4);
		sortedRanges.take(PLAIN);
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, sortedIndices);
		GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, PLAIN * 4 * 24L, GL15.GL_DYNAMIC_DRAW);
		GL15.nglBufferSubData(GL31.GL_COPY_WRITE_BUFFER, 0L, PLAIN * 24L, p);
		MemoryUtil.nmemFree(p);
		regions = GL15.glGenBuffers();
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, regions);
		GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, grid.regions * 16L, GL15.GL_DYNAMIC_DRAW);
		commands = new Commands(gpu);
	}

	/** Six indices of quad {@code q}, 32 bits each. */
	static void quad(long at, int q) {
		int v = q * 4;
		MemoryUtil.memPutInt(at, v);
		MemoryUtil.memPutInt(at + 4, v + 1);
		MemoryUtil.memPutInt(at + 8, v + 2);
		MemoryUtil.memPutInt(at + 12, v + 2);
		MemoryUtil.memPutInt(at + 16, v + 3);
		MemoryUtil.memPutInt(at + 20, v);
	}

	/** The regions have other places in the world. */
	void origins(Grid grid) {
		if (!gpu.indirect) return;
		long p = MemoryUtil.nmemAllocChecked(grid.regions * 16L);
		for (int r = 0; r < grid.regions; r++) {
			MemoryUtil.memPutInt(p + r * 16L, grid.regionX[r] << 7);
			MemoryUtil.memPutInt(p + r * 16L + 4, (grid.regionY[r] << 2) + grid.minY << 4);
			MemoryUtil.memPutInt(p + r * 16L + 8, grid.regionZ[r] << 7);
			MemoryUtil.memPutInt(p + r * 16L + 12, 0);
		}
		stream.copy(p, grid.regions * 16L, regions, 0L);
		MemoryUtil.nmemFree(p);
	}

	/** A range for the indices of {@code quads} sorted quads. */
	int takeSorted(int quads) {
		int r = sortedRanges.take(quads);
		if (r != 0) return r;
		// a bigger buffer with the same ranges in it
		int old = sortedRanges.capacity(), size = Math.max(old * 2, old + quads * 2);
		int bigger = GL15.glGenBuffers();
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, bigger);
		GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, size * 24L, GL15.GL_DYNAMIC_DRAW);
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, sortedIndices);
		GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER, GL31.GL_COPY_WRITE_BUFFER, 0L, 0L, old * 24L);
		GL15.glDeleteBuffers(sortedIndices);
		sortedIndices = bigger;
		sortedRanges.grow(size);
		moved.run();
		return sortedRanges.take(quads);
	}

	/** Where the {@code n} commands of a list are written; the lists of the layers have the layers' numbers. */
	long write(int list, int n) {
		return commands.write(list, n);
	}

	void written(int list) {
		commands.written(list);
	}

	/** Draws the batches {@code from} to {@code to} of a layer with the program in use. */
	void draw(Layer layer, Grid grid, int from, int to) {
		draw(layer, layer.batches, layer.id, grid, from, to);
	}

	/** {@code list}: where the commands were written. */
	void draw(Layer layer, Batches b, int list, Grid grid, int from, int to) {
		if (from >= to) return;
		int type = layer.sorted ? GL11.GL_UNSIGNED_INT : GL11.GL_UNSIGNED_SHORT, heap = -1;
		if (gpu.indirect) GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, commands.buffer(list));
		for (int i = from; i < to; i++) {
			if (b.heap[i] != heap) GL30.glBindVertexArray(layer.heaps.list.get(heap = b.heap[i]).vao);
			if (gpu.indirect) {
				if (type < 0) GL43.glMultiDrawElementsIndirect(GL11.GL_TRIANGLES, type, b.from[i] * 20L, b.count[i], 0);
			} else {
				int r = b.region[i];
				GL30.glVertexAttribI4i(Heaps.REGION, grid.regionX[r] << 7, (grid.regionY[r] << 2) + grid.minY << 4, grid.regionZ[r] << 7, 0);
				long p = commands.address(list);
				int n = commands.size(list), f = b.from[i];
				if (single) {
					for (int c = f, end = f + b.count[i]; c < end; c++) {
						if (type < 0) GL32.nglDrawElementsBaseVertex(GL11.GL_TRIANGLES, MemoryUtil.memGetInt(p + n * 8L + c * 4L), type, MemoryUtil.memGetLong(p + c * 8L), MemoryUtil.memGetInt(p + n * 12L + c * 4L));
					}
					calls += b.count[i] - 1;
				} else {
					if (type < 0) GL32.nglMultiDrawElementsBaseVertex(GL11.GL_TRIANGLES, p + n * 8L + f * 4L, type, p + f * 8L, b.count[i], p + n * 12L + f * 4L);
				}
			}
			calls++;
		}
		rest();
	}

	/** How far each section of a region has faded in, one byte each; {@code at} is what {@link Engine.Programs#use} gave. */
	void fades(int at, long values) {
		GL30.nglUniform1uiv(at, 64, values);
	}

	void rest() {
		GL30.glBindVertexArray(spare);
	}

	/** Between two frames. */
	void frame() {
		stream.frame();
	}

	void close() {
		stream.close();
		commands.close();
		GL15.glDeleteBuffers(quadIndices);
		GL15.glDeleteBuffers(sortedIndices);
		GL15.glDeleteBuffers(regions);
		GL30.glBindVertexArray(0);
		GL30.glDeleteVertexArrays(spare);
	}
}
