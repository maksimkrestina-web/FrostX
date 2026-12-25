package dev.nitrogenium.render.post;

import com.mojang.renderpearl.backend.opengl.GlStateManager;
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
 * <p>
 * {@link GlState#restore()} builds on this: it puts back only the texture units the passes
 * bound and only the caps whose saved value differs from the pass baseline, so a frame with the
 * built-in shaders costs a handful of state calls on top of its draws, and no queries.
 */
public final class GlStateCache {
	private static boolean broken;
	/** null until checked: whether the command-encoder accessor mixin is applied (it can be left out). */
	private static Boolean encoderPatched;
	/** The device and its command encoder, looked up once instead of on every restore. */
	private static Object encoderDevice;
	private static GlCommandEncoderAccessor encoder;
	private static GlStateManager state;

	private GlStateCache() {
	}

	public static boolean usable() {
		if (broken || !NitrogeniumConfig.get().cachedGlState) return false;
		if (encoderPatched == null) {
			try {
				encoderPatched = glEncoder() != null;
			} catch (Throwable t) {
				encoderPatched = false;
			}
			if (!encoderPatched) {
				Nitrogenium.LOGGER.warn("[Nitrogenium] GL command encoder not found: built-in shaders query the driver for GL state (slower)");
			}
		}
		return encoderPatched;
	}

	/**
	 * The OpenGL command encoder. Newer versions hand out a validating wrapper whose private field holds
	 * the real one, under a name that changes between versions, so the field is found by its value.
	 * Null if it is not there (Vulkan backend, mixin left out).
	 */
	private static GlCommandEncoderAccessor glEncoder() throws IllegalAccessException {
		Object e = RenderSystem.getDevice().createCommandEncoder();
		if (e instanceof GlCommandEncoderAccessor a) return a;
		for (java.lang.reflect.Field f : e.getClass().getDeclaredFields()) {
			if (f.getType().isPrimitive() || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
			f.setAccessible(true);
			if (f.get(e) instanceof GlCommandEncoderAccessor a) return a;
		}
		return null;
	}

	/** 26.4: the tracked state belongs to the device instead of being static. Throws without an OpenGL device. */
	public static GlStateManager gl() {
		var device = RenderSystem.getDevice();
		if (device != encoderDevice || state == null) {
			try {
				encoder = glEncoder();
			} catch (IllegalAccessException e) {
				encoder = null;
			}
			if (encoder == null) throw new IllegalStateException("no OpenGL command encoder");
			state = encoder.nitrogenium$stateManager();
			encoderDevice = device;
		}
		return state;
	}

	static void disable(Throwable t) {
		if (broken) return;
		broken = true;
		Nitrogenium.LOGGER.warn("[Nitrogenium] GL state cache unavailable, querying the driver instead", t);
	}

	static boolean blend() {
		return gl().blendEnable[0]; // 26.3: enable flags per color target, one shared BlendState
	}

	static boolean depthTest() {
		return gl().depth.mode.enabled;
	}

	static boolean depthMask() {
		return gl().depth.mask;
	}

	/** The blend function as the game last set it; it only sends changes, so ours must not stay. */
	static void restoreBlendFunc() {
		org.lwjgl.opengl.GL14.glBlendFuncSeparate(gl().blend.srcRgb, gl().blend.dstRgb,
				gl().blend.srcAlpha, gl().blend.dstAlpha);
	}

	static int depthFunc() {
		return gl().depth.func;
	}

	static boolean cull() {
		return gl().cull.enable.enabled;
	}

	static boolean scissor() {
		return gl().scissor.mode.enabled;
	}

	static boolean polygonOffset() {
		return gl().polyOffset.fill.enabled;
	}

	static float polygonOffsetFactor() {
		return gl().polyOffset.factor;
	}

	static float polygonOffsetUnits() {
		return gl().polyOffset.units;
	}

	static void colorMask(boolean[] out) {
		// 26.1+: the cached color mask is one int (26.2: one per color target, [0] = the main one), red/green/blue/alpha in bits 0..3
		int m = gl().COLOR_MASK[0];
		out[0] = (m & 1) != 0;
		out[1] = (m & 2) != 0;
		out[2] = (m & 4) != 0;
		out[3] = (m & 8) != 0;
	}

	/** Index of the active unit (0 = GL_TEXTURE0), as GlStateManager stores it. */
	static int activeTextureUnit() {
		int v = gl().activeTexture;
		return v >= org.lwjgl.opengl.GL13.GL_TEXTURE0 ? v - org.lwjgl.opengl.GL13.GL_TEXTURE0 : v;
	}

	/** 0 for a texture that is gone and one that is not known. */
	static int boundTexture(int unit) {
		return unit < gl().TEXTURES.length ? Math.max(0, gl().TEXTURES[unit].binding) : 0;
	}

	static int readFramebuffer() {
		return gl().readFbo;
	}

	static int drawFramebuffer() {
		return gl().writeFbo;
	}

	/** The next render pass binds its program again (we bound ours with raw GL). */
	public static void invalidateProgram() {
		gl();
		encoder.nitrogenium$setLastPipeline(null);
	}
}
