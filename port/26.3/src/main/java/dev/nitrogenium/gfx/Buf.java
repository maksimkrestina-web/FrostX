package dev.nitrogenium.gfx;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.blaze3d.systems.RenderSystem;

import java.nio.ByteBuffer;

/** Bytes on the graphics card: corners of shapes or numbers for shaders. */
public final class Buf implements AutoCloseable {
	final GpuBuffer buffer;

	private Buf(GpuBuffer buffer) {
		this.buffer = buffer;
	}

	/** Shapes, which never change. */
	public static Buf shapes(String name, ByteBuffer data) {
		return new Buf(RenderSystem.getDevice().createBuffer(() -> "nitrogenium " + name, GpuBuffer.USAGE_VERTEX, data));
	}

	/** Room for numbers. */
	public static Buf numbers(String name, int size) {
		return new Buf(RenderSystem.getDevice().createBuffer(() -> "nitrogenium " + name, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, size));
	}

	/** From its beginning. */
	public void write(ByteBuffer data) {
		RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(0, data.remaining()), data);
	}

	/** Its number for OpenGL. */
	public int gl() {
		return ((GlBuffer) buffer).handle;
	}

	@Override
	public void close() {
		buffer.close();
	}
}
