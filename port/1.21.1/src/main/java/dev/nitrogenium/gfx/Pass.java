package dev.nitrogenium.gfx;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.render.post.GlState;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/** Drawing into a picture, from {@link #into} to {@link #close}. While it lasts nothing may be written to the card. */
public final class Pass implements AutoCloseable {
	/** How a picture is read: its points; softly between them; as the game reads its blocks, from smaller copies far away; the same. */
	public enum Read { POINT, SOFT, SMALL, BLOCKS }

	private static final int UNITS = 8;
	private static int target, indices, room;
	private static final int[] SHAPES = new int[Paint.Form.values().length], SAMPLERS = new int[Read.values().length];
	private static Buf air;

	private Paint paint;
	private int used;

	private Pass() {
	}

	/** Before a pass: it will draw quads, no more than so many at once. */
	public static void quads(int most) {
		if (most <= room) return;
		room = Math.max(4096, Integer.highestOneBit(most) * 2);
		IntBuffer b = MemoryUtil.memAllocInt(room * 6);
		for (int i = 0; i < room; i++) b.put(i * 4).put(i * 4 + 1).put(i * 4 + 2).put(i * 4 + 2).put(i * 4 + 3).put(i * 4);
		b.flip();
		if (indices == 0) indices = GL15.glGenBuffers();
		GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, indices);
		GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, b, GL15.GL_STATIC_DRAW);
		MemoryUtil.memFree(b);
	}

	private static int sampler(int min, int mag) {
		int s = GL33.glGenSamplers();
		GL33.glSamplerParameteri(s, GL11.GL_TEXTURE_MIN_FILTER, min);
		GL33.glSamplerParameteri(s, GL11.GL_TEXTURE_MAG_FILTER, mag);
		GL33.glSamplerParameteri(s, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
		GL33.glSamplerParameteri(s, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
		return s;
	}

	private static void begin() {
		target = GL30.glGenFramebuffers();
		for (int i = 0; i < SHAPES.length; i++) SHAPES[i] = GL30.glGenVertexArrays();
		SAMPLERS[Read.POINT.ordinal()] = sampler(GL11.GL_NEAREST, GL11.GL_NEAREST);
		SAMPLERS[Read.SOFT.ordinal()] = sampler(GL11.GL_LINEAR, GL11.GL_LINEAR);
		SAMPLERS[Read.SMALL.ordinal()] = SAMPLERS[Read.BLOCKS.ordinal()] = sampler(GL11.GL_NEAREST_MIPMAP_LINEAR, GL11.GL_NEAREST);
		air = Buf.numbers("air", 48);
	}

	/**
	 * @param empty the picture is emptied first
	 * @param depth may be null; {@code far}: it is emptied first
	 */
	public static Pass into(String name, Pic color, boolean empty, Pic depth, boolean far) {
		if (target == 0) begin();
		blow();
		GlState.save(UNITS);
		GlState.markCapsChanged();
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color.id, 0);
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depth == null ? 0 : depth.id, 0);
		if (GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
			GlState.restore();
			throw new IllegalStateException("the graphics driver cannot draw into " + name);
		}
		GL11.glViewport(0, 0, color.width(), color.height());
		if (empty) GL30.glClearBufferfv(GL11.GL_COLOR, 0, new float[4]);
		if (depth != null && far) {
			GL11.glDepthMask(true);
			GL30.glClearBufferfv(GL11.GL_DEPTH, 0, new float[]{1f});
		}
		return new Pass();
	}

	/** The numbers of the game's air right now. */
	private static void blow() {
		float[] c = RenderSystem.getShaderFogColor();
		ByteBuffer b = MemoryUtil.memAlloc(48);
		b.putFloat(c[0]).putFloat(c[1]).putFloat(c[2]).putFloat(c[3]).putFloat(RenderSystem.getShaderFogStart()).putFloat(RenderSystem.getShaderFogEnd()).putFloat(RenderSystem.getShaderFogShape().getIndex()).putFloat(0f);
		b.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(0f).flip();
		air.write(b);
		MemoryUtil.memFree(b);
	}

	private static void set(int what, boolean on) {
		if (on) GL11.glEnable(what);
		else GL11.glDisable(what);
	}

	/** What follows is drawn so. */
	public void paint(Paint p) {
		int program = p.program().id;
		GL20.glUseProgram(program);
		if (paint == null || paint.form != p.form) {
			GL30.glBindVertexArray(SHAPES[p.form.ordinal()]);
			if (p.form != Paint.Form.ALL) GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indices);
		}
		paint = p;
		set(GL11.GL_CULL_FACE, p.cull);
		set(GL11.GL_BLEND, p.blend);
		if (p.blend) GL14.glBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
		// nothing is written to the depth either while it is not looked at
		set(GL11.GL_DEPTH_TEST, p.test || p.write);
		GL11.glDepthFunc(p.test ? GL11.GL_LEQUAL : GL11.GL_ALWAYS);
		GL11.glDepthMask(p.write);
		GL11.glColorMask(p.color, p.color, p.color, p.color);
	}

	public void numbers(String name, Buf b, int from, int size) {
		GL30.glBindBufferRange(GL31.GL_UNIFORM_BUFFER, Paint.BLOCKS.indexOf(name), b.gl(), from, size);
	}

	/** The numbers of the game's air under the name "Fog". */
	public void air() {
		numbers("Fog", air, 0, 48);
	}

	public void picture(String name, Pic p, Read how) {
		int unit = paint.unit(name);
		if (unit < 0) return;
		used = Math.max(used, unit + 1);
		GlState.bindTex(unit, p.id);
		GL33.glBindSampler(unit, SAMPLERS[how.ordinal()]);
	}

	public void shapes(Buf b) {
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, b.gl());
		boolean model = paint.form == Paint.Form.MODEL;
		int step = model ? 20 : 12;
		long at = model ? 8L : 0L;
		for (int i = 0; i < (model ? 4 : 3); i++) GL20.glEnableVertexAttribArray(i);
		GL30.glVertexAttribIPointer(0, 2, GL11.GL_SHORT, step, at);
		GL30.glVertexAttribIPointer(1, 2, GL11.GL_SHORT, step, at + 4);
		GL20.glVertexAttribPointer(2, 4, GL11.GL_UNSIGNED_BYTE, true, step, at + 8);
		if (model) GL20.glVertexAttribPointer(3, 2, GL11.GL_FLOAT, false, step, 0L);
	}

	public void draw(int quad, int quads) {
		GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, GL11.GL_UNSIGNED_INT, quad * 24L);
	}

	/** One triangle over everything. */
	public void all() {
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
	}

	@Override
	public void close() {
		for (int i = 0; i < used; i++) GL33.glBindSampler(i, 0);
		// they belong to somebody else and may be gone before the next pass
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, 0, 0);
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, 0, 0);
		GlState.replace();
		GlState.restore();
	}
}
