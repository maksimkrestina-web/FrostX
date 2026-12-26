package dev.nitrogenium.render.light;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.system.MemoryUtil;

/**
 * The uniform block {@code NitroFrame} (see {@code frame.glsl}; the order of the {@code put} calls in
 * {@link Lighting} is the order of its fields). A frame goes through four stages that differ in one number, so the
 * block is stored once per stage and switching a stage is one bind. The buffer holds several frames in turn: the GPU
 * may still be reading the last ones.
 */
final class FrameBlock {
	/** Far above what the game uses. */
	static final int BINDING = 15;
	static final int FLOATS = 6 * 16 + 20 * 4;
	/** The interface; also outside a frame. */
	static final int GUI = 0;
	/** The solid world, before the air is drawn over it. */
	static final int SOLID = 1;
	/** What is drawn after that: every pixel brings its own air. */
	static final int AFTER_AIR = 2;
	static final int HAND = 3;

	private static final int STAGES = 4, FRAMES = 3;
	private static final FloatBuffer DATA = MemoryUtil.memCallocFloat(FLOATS);
	private static int buffer, stride, frame, stateAt;

	private FrameBlock() {
	}

	/** Creates the buffer (all zero: the interface stage) and binds it. */
	static void ensure() {
		if (buffer != 0) return;
		int align = Math.max(16, GL11.glGetInteger(GL31.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT));
		stride = (FLOATS * 4 + align - 1) / align * align;
		buffer = GL15.glGenBuffers();
		GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, buffer);
		ByteBuffer zero = MemoryUtil.memCalloc(stride * STAGES * FRAMES);
		try {
			GL15.glBufferData(GL31.GL_UNIFORM_BUFFER, zero, GL15.GL_DYNAMIC_DRAW);
		} finally {
			MemoryUtil.memFree(zero);
		}
		stage(GUI);
	}

	static void begin() {
		DATA.clear();
	}

	static void put(float x, float y, float z, float w) {
		DATA.put(x).put(y).put(z).put(w);
	}

	static void put(Matrix4f m) {
		m.get(DATA);
		DATA.position(DATA.position() + 16);
	}

	/** {@code nfState}: its first number is the stage. */
	static void putState(float y, float z, float w) {
		stateAt = DATA.position();
		put(0, y, z, w);
	}

	/** Sends the values put since {@link #begin} to the GPU, for every stage. */
	static void upload() {
		if (DATA.position() != FLOATS) throw new IllegalStateException("frame block: " + DATA.position() + " of " + FLOATS + " floats");
		DATA.flip();
		ensure();
		frame = (frame + 1) % FRAMES;
		GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, buffer);
		for (int s = 0; s < STAGES; s++) {
			DATA.put(stateAt, s);
			GL15.glBufferSubData(GL31.GL_UNIFORM_BUFFER, offset(s), DATA);
		}
	}

	private static long offset(int stage) {
		return (long) (frame * STAGES + stage) * stride;
	}

	static void stage(int stage) {
		GL30.glBindBufferRange(GL31.GL_UNIFORM_BUFFER, BINDING, buffer, offset(stage), FLOATS * 4L);
	}
}
