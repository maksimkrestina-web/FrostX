package dev.nitrogenium.render.post;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Brackets the mod's raw-GL passes: {@link #save} remembers the state of the game's renderer and sets a known one,
 * {@link #restore} puts it back, so Blaze3D's own state tracking stays valid. Render thread only, not nested.
 */
public final class GlState {
	/** Texture units a pass may use for its own inputs. */
	public static final int UNITS = 10;
	private static int vao;

	private GlState() {
	}

	private static final class Saved {
		int program, drawFbo, readFbo, vao, activeTex;
		int units;
		/** Saved from GlStateManager: program, VAO, viewport, samplers and clear depth are left to Blaze3D. */
		boolean fromCache;
		final int[] viewport = new int[4];
		final int[] textures = new int[UNITS];
		final int[] samplers = new int[UNITS];
		boolean blend, depthTest, cull, scissor, depthMask, polyOffset;
		int arrayBuffer, depthFunc;
		float polyFactor, polyUnits, clearDepth;
		final boolean[] colorMask = new boolean[4];
	}

	private static final Saved SAVED = new Saved();
	private static boolean samplersSupported = true;
	/** Texture units whose binding changed since {@link #save}: only these are bound back. Bit 0 is always restored. */
	private static int touchedUnits;
	/** Unit that glActiveTexture last selected (tracked, never queried). */
	private static int activeUnit;
	/**
	 * Something other than {@link #baseline()} changed enable caps, depth or colour masks since the last
	 * baseline (shadow pass, light overlay): restore then sets every cap instead of only the differences.
	 */
	private static boolean capsChanged;

	/** For raw-GL passes outside this class that enable caps or change masks (light overlay). */
	public static void markCapsChanged() {
		capsChanged = true;
	}

	/**
	 * Saves the GL state the passes touch, then sets {@link #baseline()}. Only texture units
	 * {@code 0..units-1} are saved: each glGet can make a threaded mobile driver or a GL translator
	 * wait for its command queue, so a pass that binds one texture saves one unit (about 20 queries
	 * instead of 50). The passes must not bind textures outside that range with {@link #bindTex}; units
	 * the game never uses may be bound freely.
	 */
	public static void save(int units) {
		save(units, false);
	}

	/**
	 * @param insidePass between two draws of an open render pass of the game: it has bound its vertex array, samplers
	 *                   and viewport and will not do it again, and its cache does not hold them, so the driver is asked
	 */
	public static void save(int units, boolean insidePass) {
		if (vao == 0) vao = GL30.glGenVertexArrays();
		Saved s = SAVED;
		s.units = units;
		s.fromCache = false;
		touchedUnits = 0;
		if (!insidePass && GlStateCache.usable()) {
			try {
				saveFromCache(s, units);
				s.fromCache = true;
			} catch (Throwable t) {
				GlStateCache.disable(t);
			}
		}
		if (!s.fromCache) saveFromDriver(s, units);
		baseline();
	}

	/** No driver round trips: the values Blaze3D's GlStateManager holds for everything it manages. */
	private static void saveFromCache(Saved s, int units) {
		s.drawFbo = GlStateCache.drawFramebuffer();
		s.readFbo = GlStateCache.readFramebuffer();
		s.activeTex = GL13.GL_TEXTURE0 + GlStateCache.activeTextureUnit();
		for (int i = 0; i < units; i++) {
			s.textures[i] = GlStateCache.boundTexture(i);
			s.samplers[i] = -1; // not tracked: unbound for the passes, rebound by Blaze3D per render pass
		}
		s.blend = GlStateCache.blend();
		s.depthTest = GlStateCache.depthTest();
		s.cull = GlStateCache.cull();
		s.scissor = GlStateCache.scissor();
		s.depthMask = GlStateCache.depthMask();
		s.polyOffset = GlStateCache.polygonOffset();
		s.polyFactor = GlStateCache.polygonOffsetFactor();
		s.polyUnits = GlStateCache.polygonOffsetUnits();
		s.depthFunc = GlStateCache.depthFunc();
		GlStateCache.colorMask(s.colorMask);
	}

	private static void saveFromDriver(Saved s, int units) {
		s.program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
		s.drawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
		s.readFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
		s.vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
		s.activeTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
		GL11.glGetIntegerv(GL11.GL_VIEWPORT, s.viewport);
		for (int i = units - 1; i >= 0; i--) {
			GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
			s.textures[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
			if (samplersSupported) {
				try {
					s.samplers[i] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
				} catch (Throwable t) {
					samplersSupported = false;
				}
			}
		}
		s.blend = GL11.glIsEnabled(GL11.GL_BLEND);
		s.depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
		s.cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
		s.scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
		s.depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
		s.polyOffset = GL11.glIsEnabled(GL11.GL_POLYGON_OFFSET_FILL);
		s.polyFactor = GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_FACTOR);
		s.polyUnits = GL11.glGetFloat(GL11.GL_POLYGON_OFFSET_UNITS);
		s.arrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
		s.depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
		s.clearDepth = GL11.glGetFloat(GL11.GL_DEPTH_CLEAR_VALUE);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer b = stack.malloc(16);
			GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, b);
			for (int i = 0; i < 4; i++) s.colorMask[i] = b.get(i) != 0;
		}
	}

	/** State every full-screen pass expects; also re-established after the shadow pass. No queries. */
	public static void baseline() {
		if (samplersSupported) {
			for (int i = 0; i < SAVED.units; i++) {
				if (SAVED.samplers[i] != 0) GL33.glBindSampler(i, 0); // -1: unknown, unbind too
			}
			GL33.glBindSampler(0, 0);
		}
		GL13.glActiveTexture(GL13.GL_TEXTURE0);
		activeUnit = 0;
		GL11.glDisable(GL11.GL_BLEND);
		GL11.glDisable(GL11.GL_DEPTH_TEST);
		GL11.glDisable(GL11.GL_CULL_FACE);
		GL11.glDisable(GL11.GL_SCISSOR_TEST);
		GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
		GL11.glDepthMask(false);
		GL11.glColorMask(true, true, true, true);
		GL30.glBindVertexArray(vao);
		capsChanged = false;
	}

	/**
	 * Puts back what the passes changed, and only that: texture units that were bound (not all saved
	 * ones), and of the caps and masks only those whose saved value differs from what
	 * {@link #baseline()} set, unless something else touched them ({@link #capsChanged}). Depth
	 * function and polygon offset are always restored (the shadow pass and the light overlay set them).
	 */
	public static void restore() {
		Saved s = SAVED;
		int mask = touchedUnits | 1;
		for (int i = s.units - 1; i >= 0; i--) {
			boolean tex = (mask & (1 << i)) != 0;
			// baseline() unbound the sampler of every saved unit that had one
			boolean smp = samplersSupported && !s.fromCache && s.samplers[i] != 0;
			if (tex) {
				GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, s.textures[i]);
			}
			if (smp) GL33.glBindSampler(i, s.samplers[i]);
		}
		GL13.glActiveTexture(s.activeTex);
		GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, s.drawFbo);
		GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, s.readFbo);
		if (capsChanged) {
			toggle(GL11.GL_BLEND, s.blend);
			toggle(GL11.GL_DEPTH_TEST, s.depthTest);
			toggle(GL11.GL_CULL_FACE, s.cull);
			toggle(GL11.GL_SCISSOR_TEST, s.scissor);
			toggle(GL11.GL_POLYGON_OFFSET_FILL, s.polyOffset);
			GL11.glDepthMask(s.depthMask);
			GL11.glColorMask(s.colorMask[0], s.colorMask[1], s.colorMask[2], s.colorMask[3]);
			capsChanged = false;
		} else {
			// baseline() disabled these and cleared the depth mask; the colour mask it left all on
			if (s.blend) GL11.glEnable(GL11.GL_BLEND);
			if (s.depthTest) GL11.glEnable(GL11.GL_DEPTH_TEST);
			if (s.cull) GL11.glEnable(GL11.GL_CULL_FACE);
			if (s.scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
			if (s.polyOffset) GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
			if (s.depthMask) GL11.glDepthMask(true);
			if (!s.colorMask[0] || !s.colorMask[1] || !s.colorMask[2] || !s.colorMask[3]) {
				GL11.glColorMask(s.colorMask[0], s.colorMask[1], s.colorMask[2], s.colorMask[3]);
			}
		}
		GL11.glPolygonOffset(s.polyFactor, s.polyUnits);
		GL11.glDepthFunc(s.depthFunc);
		if (s.fromCache) {
			// GL now matches GlStateManager again; Blaze3D re-applies viewport, VAO, buffers, samplers
			// and clear values for every render pass, and binds its program again after this:
			try {
				GlStateCache.invalidateProgram();
			} catch (Throwable t) {
				GlStateCache.disable(t);
				GL20.glUseProgram(0);
			}
			return;
		}
		GL20.glUseProgram(s.program);
		GL30.glBindVertexArray(s.vao);
		GL11.glViewport(s.viewport[0], s.viewport[1], s.viewport[2], s.viewport[3]);
		GL11.glClearDepth(s.clearDepth);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, s.arrayBuffer);
	}

	private static void toggle(int cap, boolean on) {
		if (on) GL11.glEnable(cap);
		else GL11.glDisable(cap);
	}

	public static void bindTex(int unit, int tex) {
		GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
		activeUnit = unit;
		touchedUnits |= 1 << unit;
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
	}

	/** The next draws add their colour to the target, until {@link #replace}. */
	public static void add() {
		capsChanged = true;
		GL11.glEnable(GL11.GL_BLEND);
		GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
	}

	/** The next draws lie over the target as thickly as their alpha says, until {@link #replace}. */
	public static void over() {
		capsChanged = true;
		GL11.glEnable(GL11.GL_BLEND);
		org.lwjgl.opengl.GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
	}

	public static void replace() {
		GL11.glDisable(GL11.GL_BLEND);
		GlStateCache.restoreBlendFunc();
	}

	/** One triangle over the whole target (the vertex shader makes it from the vertex number). */
	public static void draw() {
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
	}
}
