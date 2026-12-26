package dev.nitrogenium.engine;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.IndexType;
import org.lwjgl.PointerBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

import java.nio.IntBuffer;

/**
 * Everything of the engine that lies on the GPU besides the vertices, and the draw calls: into a pass of the game, on
 * whatever it draws with, or, for shadow maps, right into the bound framebuffer of OpenGL.
 */
final class Painter {
	/** Quads with an order of their own start after this many in their plain order (what one section can have, and more). */
	static final int PLAIN = 32768;

	final Gpu gpu;
	final Stream stream;
	/** Indices of {@link Layer#MOST} quads, 16 bits; and of sorted ones, 32 bits, the plain order first. */
	final GpuBuffer quadIndices;
	GpuBuffer sortedIndices;
	Ranges sortedRanges;
	/** Origin of every region in blocks. */
	final GpuBuffer regions;
	private final Commands commands;
	/** The pass of the game that is open; null for shadow maps. */
	RenderPass pass;
	/** Called when {@link #sortedIndices} is another buffer. */
	Runnable moved = () -> {
	};
	/** Every command by itself. Translators from OpenGL to a phone's OpenGL ES take lists of commands apart in costly ways. */
	boolean single;
	/** Calls of the last frame. */
	int calls;
	private IntBuffer row;

	Painter(Gpu gpu, Grid grid, long streamBytes) {
		this.gpu = gpu;
		stream = new Stream(gpu, streamBytes);
		long bytes = Layer.MOST * 12L, p = MemoryUtil.nmemAllocChecked(PLAIN * 24L);
		for (int q = 0; q < Layer.MOST; q++) {
			int v = q * 4;
			long a = p + q * 12L;
			MemoryUtil.memPutInt(a, v | v + 1 << 16);
			MemoryUtil.memPutInt(a + 4, v + 2 | v + 2 << 16);
			MemoryUtil.memPutInt(a + 8, v + 3 | v << 16);
		}
		quadIndices = gpu.device.createBuffer(() -> "Nitrogenium quads", GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST, bytes);
		stream.copy(p, bytes, quadIndices, 0L);
		for (int q = 0; q < PLAIN; q++) quad(p + q * 24L, q);
		sortedRanges = new Ranges(PLAIN * 4);
		sortedRanges.take(PLAIN);
		sortedIndices = sortedBuffer(PLAIN * 4);
		stream.copy(p, PLAIN * 24L, sortedIndices, 0L);
		MemoryUtil.nmemFree(p);
		regions = gpu.device.createBuffer(() -> "Nitrogenium regions", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, grid.regions * 16L);
		commands = new Commands(gpu, stream);
	}

	private GpuBuffer sortedBuffer(int quads) {
		return gpu.device.createBuffer(() -> "Nitrogenium sorted quads", GpuBuffer.USAGE_INDEX | GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_COPY_SRC, quads * 24L);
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
		GpuBuffer bigger = sortedBuffer(size);
		gpu.device.createCommandEncoder().copyToBuffer(sortedIndices.slice(0L, old * 24L), bigger.slice(0L, old * 24L));
		sortedIndices.close();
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
		if (pass == null) {
			alone(layer, b, list, grid, from, to);
			return;
		}
		pass.setIndexBuffer(layer.sorted ? sortedIndices : quadIndices, layer.sorted ? IndexType.INT : IndexType.SHORT);
		if (gpu.indirect) pass.setVertexBuffer(1, regions.slice());
		GpuBuffer buffer = gpu.indirect ? commands.buffer(list) : null;
		int heap = -1;
		for (int i = from; i < to; i++) {
			if (b.heap[i] != heap) pass.setVertexBuffer(0, layer.heaps.list.get(heap = b.heap[i]).buffer.slice());
			if (buffer != null) {
				for (int at = b.from[i], n = b.count[i], m; n > 0; n -= m, at += m) {
					m = Math.min(n, gpu.mostIndirect);
					pass.drawIndexedIndirect(buffer.slice(at * 20L, m * 20L), m);
					calls++;
				}
			} else {
				pass.setVertexBuffer(1, regions.slice(b.region[i] * 16L, 16L));
				direct(list, b.from[i], b.count[i], layer.sorted ? 4 : 2);
			}
		}
	}

	private void direct(int list, int from, int count, int indexBytes) {
		long p = commands.address(list);
		int all = commands.size(list);
		long offsets = p + from * 8L, counts = p + all * 8L + from * 4L, bases = p + all * 12L + from * 4L;
		if (gpu.separate && !single) {
			pass.multiDrawIndexed(PointerBuffer.create(offsets, count), MemoryUtil.memIntBuffer(counts, count), MemoryUtil.memIntBuffer(bases, count), count);
			calls++;
			return;
		}
		if (gpu.interleaved && !single) {
			if (row == null || row.capacity() < count * 3) {
				if (row != null) MemoryUtil.memFree(row);
				row = MemoryUtil.memAllocInt(count * 6);
			}
			for (int at = 0, n; at < count; at += n) {
				n = Math.min(count - at, gpu.mostInterleaved);
				row.clear();
				for (int i = at; i < at + n; i++) {
					row.put((int) (MemoryUtil.memGetLong(offsets + i * 8L) / indexBytes)).put(MemoryUtil.memGetInt(counts + i * 4L)).put(MemoryUtil.memGetInt(bases + i * 4L));
				}
				pass.multiDrawIndexed(row.flip(), 1, 0, n);
				calls++;
			}
			return;
		}
		for (int i = 0; i < count; i++) {
			pass.drawIndexed(MemoryUtil.memGetInt(counts + i * 4L), 1, (int) (MemoryUtil.memGetLong(offsets + i * 8L) / indexBytes), MemoryUtil.memGetInt(bases + i * 4L), 0);
			calls++;
		}
	}

	/** Into the bound framebuffer, with the program in use. */
	private void alone(Layer layer, Batches b, int list, Grid grid, int from, int to) {
		int type = layer.sorted ? GL11.GL_UNSIGNED_INT : GL11.GL_UNSIGNED_SHORT, heap = -1;
		if (gpu.indirect) GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, Gpu.name(commands.buffer(list)));
		for (int i = from; i < to; i++) {
			if (b.heap[i] != heap) layer.heaps.bind(heap = b.heap[i]);
			if (gpu.indirect) {
				GL43.glMultiDrawElementsIndirect(GL11.GL_TRIANGLES, type, b.from[i] * 20L, b.count[i], 0);
			} else {
				int r = b.region[i];
				GL30.glVertexAttribI4i(Heaps.REGION, grid.regionX[r] << 7, (grid.regionY[r] << 2) + grid.minY << 4, grid.regionZ[r] << 7, 0);
				long p = commands.address(list);
				int n = commands.size(list), f = b.from[i];
				if (single) {
					for (int c = f, end = f + b.count[i]; c < end; c++) {
						GL32.nglDrawElementsBaseVertex(GL11.GL_TRIANGLES, MemoryUtil.memGetInt(p + n * 8L + c * 4L), type, MemoryUtil.memGetLong(p + c * 8L), MemoryUtil.memGetInt(p + n * 12L + c * 4L));
					}
					calls += b.count[i] - 1;
				} else {
					GL32.nglMultiDrawElementsBaseVertex(GL11.GL_TRIANGLES, p + n * 8L + f * 4L, type, p + f * 8L, b.count[i], p + n * 12L + f * 4L);
				}
			}
			calls++;
		}
		GL30.glBindVertexArray(0);
	}

	/** How far each section of a region has faded in, one byte each. */
	void fades(int at, long values) {
		pass.setUniform("NeFade", gpu.device.createCommandEncoder().transientMemory().uploadGpu(MemoryUtil.memByteBuffer(values, 256), gpu.uniformAlignment, GpuBuffer.USAGE_UNIFORM));
	}

	/** Between two frames. */
	void frame() {
		stream.frame();
	}

	void close() {
		stream.close();
		commands.close();
		quadIndices.close();
		sortedIndices.close();
		regions.close();
		if (row != null) MemoryUtil.memFree(row);
		row = null;
	}
}
