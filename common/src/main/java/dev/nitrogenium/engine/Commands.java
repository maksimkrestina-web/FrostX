package dev.nitrogenium.engine;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL40;
import org.lwjgl.opengl.GL44;
import org.lwjgl.system.MemoryUtil;

/**
 * The draw commands of each layer as the driver reads them. They stay until the layer's list changes; then they are
 * written to another buffer, because the GPU may still be drawing with the last one.
 * <p>
 * With indirect drawing 20 bytes each: indices, instances, first index, base vertex, region. Otherwise three arrays in
 * the program's memory: offsets of the first index (8 bytes each), numbers of indices, base vertices.
 */
final class Commands {
	private static final int FLAGS = GL30.GL_MAP_WRITE_BIT | GL44.GL_MAP_PERSISTENT_BIT | GL44.GL_MAP_COHERENT_BIT;
	private static final int COPIES = 4;
	/** Lists: the layers, then one for each shadow map. */
	static final int LAYERS = 24, SHADOWS = 8;

	private final boolean indirect, mapped;
	private final Slot[] slots = new Slot[LAYERS];

	private static final class Slot {
		final int[] buffer = new int[COPIES];
		final long[] address = new long[COPIES], bytes = new long[COPIES], fence = new long[COPIES];
		int now, n;
		boolean used;
	}

	Commands(Gpu gpu) {
		indirect = gpu.indirect;
		mapped = gpu.mapped;
		for (int i = 0; i < LAYERS; i++) slots[i] = new Slot();
	}

	long write(int layer, int n) {
		Slot s = slots[layer];
		s.n = n;
		long need = Math.max(64, n) * (indirect ? 20L : 16L);
		if (!indirect || !mapped) {
			if (s.bytes[0] < need) {
				if (s.address[0] != 0) MemoryUtil.nmemFree(s.address[0]);
				s.address[0] = MemoryUtil.nmemAllocChecked(s.bytes[0] = need + need / 2);
			}
			return s.address[0];
		}
		if (s.used) { // the GPU has all draws with it by now
			s.fence[s.now] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
			s.now = (s.now + 1) % COPIES;
			s.used = false;
		}
		int i = s.now;
		if (s.fence[i] != 0) {
			GL32.glClientWaitSync(s.fence[i], GL32.GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L);
			GL32.glDeleteSync(s.fence[i]);
			s.fence[i] = 0;
		}
		if (s.bytes[i] < need) {
			if (s.buffer[i] != 0) GL15.glDeleteBuffers(s.buffer[i]);
			s.buffer[i] = GL15.glGenBuffers();
			s.bytes[i] = need + need / 2;
			GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, s.buffer[i]);
			GL44.glBufferStorage(GL40.GL_DRAW_INDIRECT_BUFFER, s.bytes[i], FLAGS);
			s.address[i] = GL30.nglMapBufferRange(GL40.GL_DRAW_INDIRECT_BUFFER, 0L, s.bytes[i], FLAGS);
			if (s.address[i] == 0) throw new IllegalStateException("cannot map a buffer of " + s.bytes[i] + " bytes");
		}
		return s.address[i];
	}

	void written(int layer) {
		if (!indirect || mapped) return;
		Slot s = slots[layer];
		if (s.buffer[0] == 0) s.buffer[0] = GL15.glGenBuffers();
		GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER, s.buffer[0]);
		GL15.nglBufferData(GL40.GL_DRAW_INDIRECT_BUFFER, s.n * 20L, s.address[0], GL15.GL_STREAM_DRAW);
	}

	int buffer(int layer) {
		Slot s = slots[layer];
		s.used = true;
		return s.buffer[s.now];
	}

	long address(int layer) {
		return slots[layer].address[0];
	}

	int size(int layer) {
		return slots[layer].n;
	}

	void close() {
		for (Slot s : slots) {
			for (int i = 0; i < COPIES; i++) {
				if (s.fence[i] != 0) GL32.glDeleteSync(s.fence[i]);
				if (s.buffer[i] != 0) GL15.glDeleteBuffers(s.buffer[i]);
				else if (s.address[i] != 0) MemoryUtil.nmemFree(s.address[i]);
				s.fence[i] = s.address[i] = s.bytes[i] = 0;
				s.buffer[i] = 0;
			}
		}
	}
}
