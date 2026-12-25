package dev.nitrogenium.gfx;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexFormat;

import java.util.OptionalDouble;
import java.util.OptionalInt;

/** Drawing into a picture, from {@link #into} to {@link #close}. While it lasts nothing may be written to the card. */
public final class Pass implements AutoCloseable {
	/** How a picture is read: its points; softly between them; softly and from its smaller copies; as the game reads its blocks. */
	public enum Read { POINT, SOFT, SMALL, BLOCKS }

	private static GpuBuffer indices;
	private static VertexFormat.IndexType type;
	/** This version draws nothing without corners, even where the shaders make them on their own. */
	private static Buf none;

	private final RenderPass pass;

	private Pass(RenderPass pass) {
		this.pass = pass;
	}

	/** Before a pass: it will draw quads, no more than so many at once. */
	public static void quads(int most) {
		var all = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		indices = all.getBuffer(most * 6);
		type = all.type();
	}

	/**
	 * @param empty the picture is emptied first
	 * @param depth may be null; {@code far}: it is emptied first
	 */
	public static Pass into(String name, Pic color, boolean empty, Pic depth, boolean far) {
		var c = RenderSystem.getDevice().createCommandEncoder();
		OptionalInt clear = empty ? OptionalInt.of(0) : OptionalInt.empty();
		if (none == null) none = Buf.shapes("no corners", java.nio.ByteBuffer.allocateDirect(64));
		return new Pass(depth == null ? c.createRenderPass(() -> "nitrogenium " + name, color.view, clear)
				: c.createRenderPass(() -> "nitrogenium " + name, color.view, clear, depth.view, far ? OptionalDouble.of(1.0) : OptionalDouble.empty()));
	}

	/** What follows is drawn so. */
	public void paint(Paint p) {
		pass.setPipeline(p.pipeline);
		if (indices != null) pass.setIndexBuffer(indices, type);
	}

	public void numbers(String name, Buf b, int from, int size) {
		pass.setUniform(name, b.buffer.slice(from, size));
	}

	/** The numbers of the game's air under the name "Fog". */
	public void air() {
		pass.setUniform("Fog", RenderSystem.getShaderFog());
	}

	public void picture(String name, Pic p, Read how) {
		// how it is read belongs to the picture here; the game's own stay as the game wants them
		if (!p.lent && how != Read.POINT) p.texture.setTextureFilter(how == Read.SOFT ? FilterMode.LINEAR : FilterMode.NEAREST, how != Read.SOFT);
		pass.bindSampler(name, p.view);
	}

	public void shapes(Buf b) {
		pass.setVertexBuffer(0, b.buffer);
	}

	public void draw(int quad, int quads) {
		pass.drawIndexed(0, quad * 6, quads * 6, 1);
	}

	/** One triangle over everything. */
	public void all() {
		pass.setVertexBuffer(0, none.buffer);
		pass.draw(0, 3);
	}

	@Override
	public void close() {
		pass.close();
	}
}
