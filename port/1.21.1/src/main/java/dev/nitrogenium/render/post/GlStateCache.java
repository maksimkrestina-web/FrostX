package dev.nitrogenium.render.post;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.BufferUploader;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.EffectInstance;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Reads the GL state Blaze3D already tracks in {@link GlStateManager} instead of asking the driver.
 * <p>
 * Every {@code glGet*}/{@code glIsEnabled} makes a threaded driver or a GL translator (GL4ES,
 * MobileGlues, ANGLE) flush its command queue and wait, so the built-in shaders used to cost about
 * 60 pipeline stalls per frame just to save and restore state. Blaze3D sets blend, depth, cull,
 * scissor, polygon offset, colour mask, textures and the viewport only through GlStateManager; the
 * bound framebuffers, which 1.21.1 does not remember, are recorded by GlStateManagerMixin.
 * <p>
 * Unlike 1.21.5+, this version keeps its program and vertex array bound between draws and skips
 * binding them again, so {@link #afterPasses()} clears those caches: the next draw binds its own.
 * <p>
 * Off with {@code cachedGlState = false}; also falls back for good if anything here fails.
 */
public final class GlStateCache {
	private static boolean broken;
	/** -1 until vanilla binds its first framebuffer (or when the tracking mixin is left out). */
	private static int readFbo = -1, drawFbo = -1;

	private GlStateCache() {
	}

	/** Called for every framebuffer bind that goes through GlStateManager. */
	public static void trackFramebuffer(int target, int framebuffer) {
		if (target == GL30.GL_FRAMEBUFFER || target == GL30.GL_READ_FRAMEBUFFER) readFbo = framebuffer;
		if (target == GL30.GL_FRAMEBUFFER || target == GL30.GL_DRAW_FRAMEBUFFER) drawFbo = framebuffer;
	}

	public static boolean usable() {
		return !broken && drawFbo >= 0 && readFbo >= 0 && NitrogeniumConfig.get().cachedGlState;
	}

	static void disable(Throwable t) {
		if (broken) return;
		broken = true;
		Nitrogenium.LOGGER.warn("[Nitrogenium] GL state cache unavailable, querying the driver instead", t);
	}

	static boolean blend() {
		return GlStateManager.BLEND.mode.enabled;
	}

	static boolean depthTest() {
		return GlStateManager.DEPTH.mode.enabled;
	}

	static boolean depthMask() {
		return GlStateManager.DEPTH.mask;
	}

	/** The blend function as the game last set it; it only sends changes, so ours must not stay. */
	static void restoreBlendFunc() {
		org.lwjgl.opengl.GL14.glBlendFuncSeparate(GlStateManager.BLEND.srcRgb, GlStateManager.BLEND.dstRgb,
				GlStateManager.BLEND.srcAlpha, GlStateManager.BLEND.dstAlpha);
	}

	static int depthFunc() {
		return GlStateManager.DEPTH.func;
	}

	static boolean cull() {
		return GlStateManager.CULL.enable.enabled;
	}

	static boolean scissor() {
		return GlStateManager.SCISSOR.mode.enabled;
	}

	static boolean polygonOffset() {
		return GlStateManager.POLY_OFFSET.fill.enabled;
	}

	static float polygonOffsetFactor() {
		return GlStateManager.POLY_OFFSET.factor;
	}

	static float polygonOffsetUnits() {
		return GlStateManager.POLY_OFFSET.units;
	}

	static void colorMask(boolean[] out) {
		out[0] = GlStateManager.COLOR_MASK.red;
		out[1] = GlStateManager.COLOR_MASK.green;
		out[2] = GlStateManager.COLOR_MASK.blue;
		out[3] = GlStateManager.COLOR_MASK.alpha;
	}

	/** Index of the active unit (0 = GL_TEXTURE0), as GlStateManager stores it. */
	static int activeTextureUnit() {
		int v = GlStateManager.activeTexture;
		return v >= GL13.GL_TEXTURE0 ? v - GL13.GL_TEXTURE0 : v;
	}

	/** 0 for a texture that is gone and one that is not known. */
	static int boundTexture(int unit) {
		return unit < GlStateManager.TEXTURES.length ? Math.max(0, GlStateManager.TEXTURES[unit].binding) : 0;
	}

	static int readFramebuffer() {
		return readFbo;
	}

	static int drawFramebuffer() {
		return drawFbo;
	}

	static void viewport(int[] out) {
		out[0] = GlStateManager.Viewport.INSTANCE.x;
		out[1] = GlStateManager.Viewport.INSTANCE.y;
		out[2] = GlStateManager.Viewport.INSTANCE.width;
		out[3] = GlStateManager.Viewport.INSTANCE.height;
	}

	/** Our passes bound their own program, vertex array and buffer with raw GL: vanilla binds again. */
	public static void afterPasses() {
		GL20.glUseProgram(0);
		ShaderInstance.lastProgramId = -1;
		ShaderInstance.lastAppliedShader = null;
		EffectInstance.lastProgramId = -1;
		EffectInstance.lastAppliedEffect = null;
		GL30.glBindVertexArray(0);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
		BufferUploader.invalidate();
	}
}
