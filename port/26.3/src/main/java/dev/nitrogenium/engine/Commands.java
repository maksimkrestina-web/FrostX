package dev.nitrogenium.engine;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import org.lwjgl.system.MemoryUtil;

/**
 * The draw commands of each layer as the GPU reads them. They stay until the layer's list changes; then they go to
 * another buffer, because the GPU may still be drawing with the last one.
 * <p>
 * With indirect drawing 20 bytes each: indices, instances, first index, base vertex, region. Otherwise three arrays in
 * the program's memory: offsets of the first index (8 bytes each), numbers of indices, base vertices.
 */
final class Commands {
	private static final int COPIES = 3;
	/** Lists: the layers, then one for each shadow map. */
	static final int LAYERS = 24, SHADOWS = 8;

	private final Gpu gpu;
	private final Stream stream;
	private final Slot[] slots = new Slot[LAYERS];

	private static final class Slot {
		final GpuBuffer[] buffer = new GpuBuffer[COPIES];
		long address, bytes;
		int now, n;
	}

	Commands(Gpu gpu, Stream stream) {
		this.gpu = gpu;
		this.stream = stream;
		for (int i = 0; i < LAYERS; i++) slots[i] = new Slot();
	}

	long write(int list, int n) {
		Slot s = slots[list];
		s.n = n;
		long need = Math.max(64, n) * (gpu.indirect ? 20L : 16L);
		if (s.bytes < need) {
			if (s.address != 0) MemoryUtil.nmemFree(s.address);
			s.address = MemoryUtil.nmemAllocChecked(s.bytes = need + need / 2);
		}
		return s.address;
	}

	void written(int list) {
		if (!gpu.indirect) return;
		Slot s = slots[list];
		if (s.n == 0) return;
		int i = s.now = (s.now + 1) % COPIES;
		long need = s.n * 20L;
		if (s.buffer[i] == null || s.buffer[i].size() < need) {
			if (s.buffer[i] != null) s.buffer[i].close();
			s.buffer[i] = gpu.device.createBuffer(() -> "Nitrogenium draws", GpuBuffer.USAGE_INDIRECT_PARAMETERS | GpuBuffer.USAGE_COPY_DST, s.bytes);
		}
		stream.copy(s.address, need, s.buffer[i], 0L);
	}

	GpuBuffer buffer(int list) {
		Slot s = slots[list];
		return s.buffer[s.now];
	}

	long address(int list) {
		return slots[list].address;
	}

	int size(int list) {
		return slots[list].n;
	}

	void close() {
		for (Slot s : slots) {
			for (int i = 0; i < COPIES; i++) {
				if (s.buffer[i] != null) s.buffer[i].close();
				s.buffer[i] = null;
			}
			if (s.address != 0) MemoryUtil.nmemFree(s.address);
			s.address = s.bytes = 0;
		}
	}
}
