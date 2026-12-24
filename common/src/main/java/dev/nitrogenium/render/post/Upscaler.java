package dev.nitrogenium.render.post;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.render.light.ShaderFiles;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

/**
 * Shader upscale for the render scale ("Smooth" filter): a clamped Catmull-Rom bicubic instead of the
 * bilinear {@code glBlitFramebuffer}, see {@code upscale.fsh}. One full-screen triangle, state saved
 * and restored like the built-in shaders. Independent of whether the built-in shaders are on.
 * <p>
 * Returns false whenever it cannot run (no sampler objects, a compile error, any GL error), and the
 * caller then blits as before; after a failure it is not tried again this session.
 */
public final class Upscaler {
	private static GlProgram program;
	private static int vao, fbo, sampler;
	private static boolean broken;
	/** The first draw is checked with glCheckFramebufferStatus/glGetError; later ones never query the driver. */
	private static boolean verified;

	private Upscaler() {
	}

	/**
	 * Draws {@code srcTex} ({@code sw} x {@code sh}) stretched over all of {@code dstTex}
	 * ({@code dw} x {@code dh}). Both are the game's own colour textures; they are attached to a
	 * private framebuffer only for the draw and detached again.
	 */
	public static boolean upscale(int srcTex, int sw, int sh, int dstTex, int dw, int dh) {
		return upscale(srcTex, sw, sh, dstTex, dw, dh, 0);
	}

	/** @param into the framebuffer that holds {@code dstTex}, if there is one that should stay in place; otherwise 0 */
	public static boolean upscale(int srcTex, int sw, int sh, int dstTex, int dw, int dh, int into) {
		if (broken || srcTex == 0 || dstTex == 0 || sw <= 0 || sh <= 0 || dw <= 0 || dh <= 0) return false;
		GlState.save(1);
		try {
			if (program == null) init();
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, into != 0 ? into : fbo);
			if (into == 0) GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dstTex, 0);
			if (!verified) {
				// errors left behind by earlier code are not ours: drain them before checking
				for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
					// drain
				}
				int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
				if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
					throw new IllegalStateException("upscale framebuffer incomplete: 0x" + Integer.toHexString(status));
				}
			}
			GL11.glViewport(0, 0, dw, dh);
			GL30.glBindVertexArray(vao);
			GL20.glUseProgram(program.id);
			GlState.bindTex(0, srcTex);
			GL33.glBindSampler(0, sampler);
			program.set("Src", 0);
			program.set("SrcSize", (float) sw, (float) sh);
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
			GL33.glBindSampler(0, 0);
			// the destination belongs to the game and is recreated on resize: never keep it attached
			if (into == 0) GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, 0, 0);
			if (!verified) {
				int err = GL11.glGetError();
				if (err != GL11.GL_NO_ERROR) throw new IllegalStateException("GL error 0x" + Integer.toHexString(err));
				verified = true;
			}
			return true;
		} catch (Throwable t) {
			broken = true;
			Nitrogenium.LOGGER.warn("[Nitrogenium] Bicubic upscale unavailable, using the plain stretch", t);
			try {
				GL33.glBindSampler(0, 0);
			} catch (Throwable ignored) {
				// sampler objects missing: nothing was bound
			}
			return false;
		} finally {
			GlState.restore();
		}
	}

	private static void init() throws java.io.IOException {
		// a LINEAR, clamped sampler object: the game's texture keeps its own filter settings
		sampler = GL33.glGenSamplers();
		if (sampler == 0) throw new IllegalStateException("no sampler objects");
		GL33.glSamplerParameteri(sampler, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
		GL33.glSamplerParameteri(sampler, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
		GL33.glSamplerParameteri(sampler, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
		GL33.glSamplerParameteri(sampler, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
		program = GlProgram.create("upscale", ShaderFiles.source("screen.vsh"), ShaderFiles.source("upscale.fsh"));
		vao = GL30.glGenVertexArrays();
		fbo = GL30.glGenFramebuffers();
	}
}
