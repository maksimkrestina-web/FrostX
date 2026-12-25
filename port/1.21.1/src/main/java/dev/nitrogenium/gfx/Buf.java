package dev.nitrogenium.gfx;

import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL31;

import java.nio.ByteBuffer;

/** Bytes on the graphics card: corners of shapes or numbers for shaders. */
public final class Buf implements AutoCloseable {
	/** A place to bind that nobody else uses. */
	private static final int PLACE = GL31.GL_COPY_WRITE_BUFFER;
	private final int id = GL15.glGenBuffers();

	private Buf() {
		GL15.glBindBuffer(PLACE, id);
	}

	/** Shapes, which never change. */
	public static Buf shapes(String name, ByteBuffer data) {
		Buf b = new Buf();
		GL15.glBufferData(PLACE, data, GL15.GL_STATIC_DRAW);
		return b;
	}

	/** Room for numbers. */
	public static Buf numbers(String name, int size) {
		Buf b = new Buf();
		GL15.glBufferData(PLACE, size, GL15.GL_DYNAMIC_DRAW);
		return b;
	}

	/** From its beginning. */
	public void write(ByteBuffer data) {
		GL15.glBindBuffer(PLACE, id);
		GL15.glBufferSubData(PLACE, 0L, data);
	}

	/** Its number for OpenGL. */
	public int gl() {
		return id;
	}

	@Override
	public void close() {
		GL15.glDeleteBuffers(id);
	}
}
