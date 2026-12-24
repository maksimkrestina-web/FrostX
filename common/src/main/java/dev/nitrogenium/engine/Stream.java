package dev.nitrogenium.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL44;
import org.lwjgl.system.MemoryUtil;

/**
 * Brings data into buffers the GPU may be reading. The bytes go into a ring that stays mapped, and the GPU copies them
 * from there when it gets to it, so neither side waits. What the GPU has not read yet is guarded by one fence per frame.
 * Without mapped buffers the driver is asked to do the same with its own means.
 */
final class Stream {
	private static final int FLAGS = GL30.GL_MAP_WRITE_BIT | GL44.GL_MAP_PERSISTENT_BIT | GL44.GL_MAP_COHERENT_BIT;
	private static final int FRAMES = 64;

	private final boolean mapped;
	private final long size;
	private int buffer;
	private long address;
	/** Written up to here; read by the GPU up to there (both only grow, places in the ring are the rest by its size). */
	private long head, tail;
	private final long[] fence = new long[FRAMES], end = new long[FRAMES];
	private int oldest, frames;
	private long marked;
	/** Times the ring was full and the frame had to wait. */
	int waits;

	Stream(Gpu gpu, long size) {
		this.mapped = gpu.mapped;
		this.size = size;
		if (!mapped) return;
		buffer = GL15.glGenBuffers();
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, buffer);
		GL44.glBufferStorage(GL31.GL_COPY_READ_BUFFER, size, FLAGS);
		address = GL30.nglMapBufferRange(GL31.GL_COPY_READ_BUFFER, 0L, size, FLAGS);
		if (address == 0L) throw new IllegalStateException("cannot map a buffer of " + size + " bytes");
	}

	/** Copies {@code bytes} (a multiple of 4) from the memory at {@code from} to {@code to} in a buffer. */
	void copy(long from, long bytes, int target, long to) {
		if (bytes <= 0) return;
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, target);
		if (!mapped) {
			GL15.nglBufferSubData(GL31.GL_COPY_WRITE_BUFFER, to, bytes, from);
			return;
		}
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, buffer);
		while (bytes > 0) {
			long n = Math.min(bytes, size / 4), place = room(n);
			MemoryUtil.memCopy(from, address + place, n);
			GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER, GL31.GL_COPY_WRITE_BUFFER, place, to, n);
			from += n;
			to += n;
			bytes -= n;
		}
	}

	/** Whether that much can be written without waiting for the GPU. */
	boolean fits(long bytes) {
		if (!mapped || bytes > size / 2) return true;
		while (head + bytes + size / 8 - tail > size) if (!release(false)) return false;
		return true;
	}

	private long room(long n) {
		long at = head % size;
		if (at + n > size) head += size - at; // not across the end
		while (head + n - tail > size) release(true);
		at = head % size;
		head += n + 15 & ~15L;
		return at;
	}

	/** What was written so far belongs to this frame. */
	void frame() {
		if (!mapped) return;
		while (frames > 0 && release(false)) {
			// the GPU is done with the oldest
		}
		if (head == marked) return;
		mark();
	}

	private void mark() {
		if (frames == FRAMES) release(true);
		int i = (oldest + frames++) % FRAMES;
		fence[i] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
		end[i] = marked = head;
	}

	private boolean release(boolean wait) {
		if (frames == 0) {
			if (!wait) return false;
			mark(); // one frame alone filled the ring
		}
		int i = oldest;
		if (!done(fence[i], wait)) return false;
		if (wait) waits++;
		GL32.glDeleteSync(fence[i]);
		tail = end[i];
		oldest = (oldest + 1) % FRAMES;
		frames--;
		return true;
	}

	/** Whether the GPU has got to the fence. {@code wait}: as long as it takes; what is written over too early turns into torn blocks. */
	static boolean done(long fence, boolean wait) {
		while (true) {
			int state = GL32.glClientWaitSync(fence, wait ? GL32.GL_SYNC_FLUSH_COMMANDS_BIT : 0, wait ? 1_000_000_000L : 0L);
			if (state == GL32.GL_WAIT_FAILED) GL11.glFinish();
			if (state != GL32.GL_TIMEOUT_EXPIRED) return true;
			if (!wait) return false;
		}
	}

	void close() {
		for (; frames > 0; frames--, oldest = (oldest + 1) % FRAMES) GL32.glDeleteSync(fence[oldest]);
		if (buffer != 0) GL15.glDeleteBuffers(buffer);
		buffer = 0;
	}
}
