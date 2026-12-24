package dev.nitrogenium.engine;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import org.lwjgl.system.MemoryUtil;

/** Brings data into buffers the GPU may be reading: through memory the game lends for a frame, copied when the GPU gets to it. */
final class Stream {
	private static final int PIECE = 1 << 20;

	private final Gpu gpu;

	Stream(Gpu gpu, long size) {
		this.gpu = gpu;
	}

	/** Copies {@code bytes} (a multiple of 4) from the memory at {@code from} to {@code to} in a buffer. */
	void copy(long from, long bytes, GpuBuffer target, long to) {
		if (bytes <= 0) return;
		CommandEncoder encoder = gpu.device.createCommandEncoder();
		while (bytes > 0) {
			int n = (int) Math.min(bytes, PIECE);
			GpuBufferSlice lent = encoder.transientMemory().uploadStaging(MemoryUtil.memByteBuffer(from, n), 16L, GpuBuffer.USAGE_COPY_SRC);
			encoder.copyToBuffer(lent.length() == n ? lent : lent.slice(0, n), target.slice(to, n)); // it lends in steps of the alignment
			from += n;
			to += n;
			bytes -= n;
		}
	}

	/** Whether that much can be written without waiting for the GPU: the game lends more memory when it has to. */
	boolean fits(long bytes) {
		return true;
	}

	void frame() {
	}

	void close() {
	}
}
