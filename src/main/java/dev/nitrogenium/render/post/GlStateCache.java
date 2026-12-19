package dev.nitrogenium.render.post;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.mixin.render.shader.GlCommandEncoderAccessor;

/**
 * Reads the GL state Blaze3D already tracks in {@link GlStateManager} instead of asking the driver.
 * <p>
 * Every {@code glGet*}/{@code glIsEnabled} makes a threaded driver or a GL translator (GL4ES,
 * MobileGlues, ANGLE) flush its command queue and wait, so the built-in shaders used to cost about
 * 60 pipeline stalls per frame just to save and restore state. Blaze3D sets blend, depth, cull,
 * scissor, polygon offset, colour mask, textures and framebuffers only through GlStateManager, and
 * re-applies viewport, VAO, samplers and clear values itself for every render pass, so the cache is
 * the state that matters. The one uncached item, the program, is handled by telling the command
 * encoder to bind its program again on the next pass.
 * <p>
 * Off with {@code cachedGlState = false}; also falls back for good if anything here fails.
 */
public final class GlStateCache {
	private static boolean broken;
	/** null until checked: whether the command-encoder accessor mixin is applied (it can be left out). */
	private static Boolean encoderPatched;

	private GlStateCache() {
	}

	public static boolean usable() {
		if (broken || !NitrogeniumConfig.get().cachedGlState) return false;
		if (encoderPatched == null) {
			try {
				encoderPatched = RenderSystem.getDevice().createCommandEncoder() instanceof GlCommandEncoderAccessor;
			} catch (Throwable t) {
				encoderPatched = false;
			}
		}
		return encoderPatched;
	}

	static void disable(Throwable t) {
		if (broken) return;
		broken = true;
		Nitrogenium.LOGGER.warn("[Nitrogenium] GL state cache unavailable, querying the driver instead", t);
	}

	static boolean blend() {
		return GlStateManager.BLEND.capState.state;
	}

	static boolean depthTest() {
		return GlStateManager.DEPTH.capState.state;
	}

	static boolean depthMask() {
		return GlStateManager.DEPTH.mask;
	}

	static int depthFunc() {
		return GlStateManager.DEPTH.func;
	}

	static boolean cull() {
		return GlStateManager.CULL.capState.state;
	}

	static boolean scissor() {
		return GlStateManager.SCISSOR.capState.state;
	}

	static boolean polygonOffset() {
		return GlStateManager.POLY_OFFSET.capFill.state;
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
		return v >= org.lwjgl.opengl.GL13.GL_TEXTURE0 ? v - org.lwjgl.opengl.GL13.GL_TEXTURE0 : v;
	}

	static int boundTexture(int unit) {
		return unit < GlStateManager.TEXTURES.length ? GlStateManager.TEXTURES[unit].boundTexture : 0;
	}

	static int readFramebuffer() {
		return GlStateManager.readFbo;
	}

	static int drawFramebuffer() {
		return GlStateManager.writeFbo;
	}

	/** The next render pass binds its program again (we bound ours with raw GL). */
	static void invalidateProgram() {
		((GlCommandEncoderAccessor) RenderSystem.getDevice().createCommandEncoder()).nitrogenium$setCurrentProgram(null);
	}
}
