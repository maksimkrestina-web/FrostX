package dev.nitrogenium.render.post;

import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.compat.Compat;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.PerformanceGovernor;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;

/**
 * Nitrogenium's built-in shaders: a post-processing chain run with raw OpenGL between the world and
 * the GUI. Steps per frame:
 * <ol>
 *   <li>right after the world is drawn (before the hand) the depth buffer is turned into distance and
 *       height, packed into an RGBA8 texture (fog, outlines);</li>
 *   <li>at the end of {@code renderWorld} (world + hand, upscaled if render scale is on) bloom is built
 *       at half resolution and below, then one composite pass applies fog, bloom, tone mapping, color
 *       grading, sharpening, aberration, vignette and grain, and the result is copied back.</li>
 * </ol>
 * All GL state touched here is saved and restored, so Blaze3D's own state tracking stays valid.
 * Any GL error at init switches the chain off and the reason is shown in the options screen.
 */
public final class PostProcessor {
	private static final int UNITS = 10;

	private static boolean initialized;
	private static String failure;
	private static GlProgram depthProg, prefilterProg, downProg, upProg, compositeProg, raysProg, copyProg, cloudProg, vlightProg, taaProg, sharpenProg;
	private static int vao;

	private static final Target depthTarget = new Target(false);
	private static final Target outTarget = new Target(false);
	/** Sun rays and volumetric light carry one channel: R8 is a quarter of the memory and bandwidth. */
	private static final Target raysTarget = new Target(true, true);
	private static final Target solidDepth = new Target(false);
	private static final Target cloudTarget = new Target(true);
	private static final Target[] history = {new Target(true), new Target(true)};
	private static int historyIndex;
	private static boolean hasHistory;
	private static final float[] prevViewProj = new float[16];
	private static double prevCamX, prevCamY, prevCamZ;
	/** View direction of the previous TAA frame (world space, unit), for the sharp-turn reset. */
	private static float prevFwdX, prevFwdY, prevFwdZ;
	private static boolean prevFwdValid;
	/** Identity of the world the history belongs to (0 = none); a new world or dimension starts fresh. */
	private static int historyWorld;
	/** History is dropped when the view turns more than about 45 degrees between two frames. */
	private static final float TAA_TURN_RESET_COS = 0.7f;
	/** Sub-pixel jitter of the frame the history was last written in (pixels). */
	private static float prevJitterX, prevJitterY;
	private static final Target vlightTarget = new Target(true, true);
	private static final long START = System.nanoTime();
	private static final Target finalDepth = new Target(false);
	private static boolean solidValid, finalValid;
	private static final float[] viewProj = new float[16];
	private static final float[] invProj = new float[16];
	private static final Matrix4f CLASSIC_PROJ = new Matrix4f();
	private static final float[] invViewRot = new float[16];
	private static final Matrix4f SCRATCH = new Matrix4f();
	private static final Matrix4f IDENTITY = new Matrix4f();
	private static final float[] shadowMat = new float[16];
	private static final float[] sunColor = {1f, 0.9f, 0.8f};
	private static float sunX = 0.5f, sunY = 0.5f, sunVisible;
	private static final org.joml.Vector3f lightDir = new org.joml.Vector3f(0, 1, 0);
	private static float lightStrength;
	private static boolean shadowsValid;
	private static Target[] down = new Target[0];
	private static Target[] up = new Target[0];
	private static int mainFbo;

	private static boolean depthValid;
	private static float camY;
	private static float far = 256;
	private static final float[] fogColor = {0.7f, 0.8f, 1f};
	private static boolean fogCaptured;
	private static long lastFrameNanos;
	private static float lastPassMs;

	private PostProcessor() {
	}

	/** One color texture with its own framebuffer. */
	private static final class Target {
		final boolean linear;
		final boolean single;
		int tex, fbo, w, h;

		Target(boolean linear) {
			this(linear, false);
		}

		/** {@code single}: one 8-bit channel (GL_R8, renderable on GL 3.0+ and GLES 3.0). */
		Target(boolean linear, boolean single) {
			this.linear = linear;
			this.single = single;
		}

		void ensure(int width, int height) {
			if (tex != 0 && w == width && h == height) return;
			if (tex == 0) {
				tex = GL11.glGenTextures();
				fbo = GL30.glGenFramebuffers();
			}
			w = width;
			h = height;
			touchedUnits |= 1 << activeUnit; // bound on whatever unit is active
			GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
			if (single) {
				GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R8, w, h, 0, GL11.GL_RED, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
			} else {
				GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
			}
			int filter = linear ? GL11.GL_LINEAR : GL11.GL_NEAREST;
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL30.GL_CLAMP_TO_EDGE);
			GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL30.GL_CLAMP_TO_EDGE);
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
		}

		/**
		 * Binds the target for a pass that overwrites every pixel (all passes here draw one full-screen
		 * triangle without blending). Its old contents are discarded first, so a tile-based mobile GPU
		 * does not load them from memory into every tile before drawing.
		 */
		void bindAsOutput() {
			GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
			GL11.glViewport(0, 0, w, h);
			discardColor();
		}

		/** Frees the texture and framebuffer; {@link #ensure} creates them again when needed. */
		void delete() {
			if (fbo != 0) GL30.glDeleteFramebuffers(fbo);
			if (tex != 0) GL11.glDeleteTextures(tex);
			tex = 0;
			fbo = 0;
			w = 0;
			h = 0;
		}
	}

	/** 1 = glInvalidateFramebuffer available (GL 4.3, ARB_invalidate_subdata, GLES 3 via translators), 0 = not, -1 = unknown. */
	private static int invalidateSupport = -1;

	/** Discards the color attachment of the bound framebuffer; a no-op where the call does not exist. */
	private static void discardColor() {
		if (invalidateSupport == -1) {
			try {
				invalidateSupport = org.lwjgl.opengl.GL.getCapabilities().glInvalidateFramebuffer != 0L ? 1 : 0;
			} catch (Throwable t) {
				invalidateSupport = 0;
			}
		}
		if (invalidateSupport != 1) return;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			org.lwjgl.opengl.GL43.glInvalidateFramebuffer(GL30.GL_FRAMEBUFFER, stack.ints(GL30.GL_COLOR_ATTACHMENT0));
		} catch (Throwable t) {
			invalidateSupport = 0;
		}
	}

	public static ShaderSettings settings() {
		return NitrogeniumConfig.get().shaders;
	}

	/** Shaders requested and possible this frame. */
	public static boolean active() {
		ShaderSettings s = settings();
		return s.enabled && failure == null && !Compat.shadersActive() && dev.nitrogenium.compat.GlContext.available();
	}

	/** Why the chain is off, or null. */
	public static String failure() {
		return failure;
	}

	public static int capturedEntityVertices() {
		return EntityCapture.vertexCount();
	}

	public static boolean shadowsValid() {
		return shadowsValid;
	}

	public static float sunVisible() {
		return sunVisible;
	}

	public static float lastPassMs() {
		return lastPassMs;
	}

	/** Heavy effects off while the governor's GPU axis is lowered (CPU or GC trouble leaves them on). */
	private static boolean reduced() {
		ShaderSettings s = settings();
		return s.autoReduce && PerformanceGovernor.get().gpuLevel() >= 1;
	}

	/** Whether the governor's first GPU step has something to switch off. */
	public static boolean autoReduceAvailable() {
		return active() && settings().autoReduce;
	}

	private static boolean reflectionsWanted(Minecraft client) {
		ShaderSettings s = settings();
		if (!s.reflections || s.reflectionStrength <= 0) return false;
		var cam = client.gameRenderer.mainCamera();
		return cam.getFogType() == net.minecraft.world.level.material.FogType.NONE;
	}

	/** Built-in clouds replace the vanilla ones while they are on. */
	public static boolean cloudsActive() {
		Minecraft mc = Minecraft.getInstance();
		return active() && settings().clouds && mc.level != null
				&& mc.level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
	}

	/** Packs the current depth buffer into {@code target}. Caller holds saved state. */
	private static void copyDepth(RenderTarget fb, Target target) {
		target.ensure(fb.width, fb.height);
		target.bindAsOutput();
		GL20.glUseProgram(copyProg.id);
		bindTex(0, ((GlTexture) fb.getDepthTexture()).glId());
		copyProg.set("DepthTex", 0);
		draw();
	}

	/** Right before translucent terrain: the depth of the solid world, for reflections. */
	public static void beforeTranslucent(Minecraft client) {
		solidValid = false;
		if (!active() || !reflectionsWanted(client)) return;
		if (!ensurePrograms()) return;
		RenderTarget fb = client.gameRenderer.mainRenderTarget();
		if (fb.getDepthTexture() == null) return;
		save(1, true);
		try {
			copyDepth(fb, solidDepth);
			solidValid = true;
		} catch (Throwable t) {
			fail("solid depth", t);
		} finally {
			restore();
		}
	}

	private static boolean needsDepth(ShaderSettings s) {
		return s.fog || s.outline > 0 || s.sunRays || s.skyEnhance > 0 || s.shadows || s.clouds || s.taa;
	}

	// ---------------------------------------------------------------- composite variants

	/** Composite features; each variant has them as compile-time constants instead of uniforms. */
	private static final int F_BLOOM = 1, F_DEPTH = 2, F_RAYS = 4, F_SHADOWS = 8, F_REFLECTIONS = 16,
			F_CLOUDS = 32, F_VLIGHT = 64, F_HAND = 128, F_SHARPEN = 256, F_ABERRATION = 512, F_OUTLINE = 1024,
			F_FOG = 2048;
	private static final String[] FEATURE_UNIFORMS = {"UseBloom", "UseDepth", "UseRays", "UseShadows",
			"UseReflections", "UseClouds", "UseVLight", "UseHand", "UseSharpen", "UseAberration", "UseOutline",
			"UseFog"};
	/** Few combinations occur in play (rays come and go with the sun); the oldest is dropped past this. */
	private static final int MAX_VARIANTS = 16;
	private static final int[] variantKeys = new int[MAX_VARIANTS];
	private static final GlProgram[] variants = new GlProgram[MAX_VARIANTS];
	private static int variantCount, variantNext;
	private static boolean variantsBroken;
	private static String compositeSource, fullscreenSource;

	/**
	 * The composite program for this frame's feature set. With the features as constants the driver
	 * removes the branches (and the registers) of everything that is off, which matters most on mobile
	 * GPUs, where one big shader is sized for its heaviest path. Each combination compiles once, on
	 * first use (a one-time hitch the first time e.g. sun rays appear); the generic program, which
	 * reads the features from uniforms, is the fallback if a variant does not compile.
	 */
	private static GlProgram compositeFor(int features) {
		if (variantsBroken || compositeSource == null) return compositeProg;
		for (int i = 0; i < variantCount; i++) {
			if (variantKeys[i] == features) return variants[i];
		}
		// Built in the background where the driver can (parallel shader compile): the generic program,
		// which gives the same picture, covers the frames until the variant is linked, so a new
		// combination (sun rays appearing, a setting toggled) no longer costs a compile hitch.
		GlProgram program;
		try {
			if (pendingVariant != null && pendingKey != features) {
				pendingVariant.delete();
				pendingVariant = null;
			}
			if (pendingVariant == null) {
				pendingVariant = GlProgram.begin("composite#" + features, fullscreenSource, compositeVariantSource(features));
				pendingKey = features;
			}
			if (!pendingVariant.ready()) return compositeProg;
			program = pendingVariant;
			pendingVariant = null;
		} catch (Throwable t) {
			pendingVariant = null;
			variantsBroken = true;
			Nitrogenium.LOGGER.warn("[Nitrogenium] Composite variants unavailable, using the generic program", t);
			return compositeProg;
		}
		int slot;
		if (variantCount < MAX_VARIANTS) {
			slot = variantCount++;
		} else {
			slot = variantNext;
			variantNext = (variantNext + 1) % MAX_VARIANTS;
			variants[slot].delete();
		}
		variantKeys[slot] = features;
		variants[slot] = program;
		return program;
	}

	private static String compositeVariantSource(int features) {
		StringBuilder defs = new StringBuilder("#define NITRO_FIXED_FEATURES\n");
		for (int i = 0; i < FEATURE_UNIFORMS.length; i++) {
			defs.append("const int ").append(FEATURE_UNIFORMS[i]).append(" = ").append((features >> i) & 1).append(";\n");
		}
		// compositeSource already carries the quality define right after #version
		return GlProgram.withDefines(compositeSource, defs.toString());
	}

	private static GlProgram pendingVariant;
	private static int pendingKey;

	private static void clearCompositeVariants() {
		for (int i = 0; i < variantCount; i++) variants[i].delete();
		java.util.Arrays.fill(variants, null);
		if (pendingVariant != null) pendingVariant.delete();
		pendingVariant = null;
		variantCount = 0;
		variantNext = 0;
		variantsBroken = false;
	}

	// ---------------------------------------------------------------- quality (compile-time)

	/** Quality the programs were built with, -1 = none built. */
	private static int builtQuality = -1;

	/**
	 * 0 low .. 3 ultra, from the shader preset; CUSTOM keeps high. It becomes {@code NITRO_QUALITY}
	 * in every program (loop counts, filter taps, noise octaves), so a lower preset is cheaper code,
	 * not the same code behind a runtime switch.
	 */
	static int quality(ShaderSettings s) {
		return switch (s.preset) {
			case LOW -> 0;
			case MEDIUM -> 1;
			case ULTRA -> 3;
			case null, default -> 2;
		};
	}

	private static String qualityDefine(int q) {
		return "#define NITRO_QUALITY " + q + "\n";
	}

	private static void init() {
		initialized = true;
		int q = quality(settings());
		String qd = qualityDefine(q);
		try {
			String vs = GlProgram.source("fullscreen.vsh");
			depthProg = GlProgram.create("depth", vs, GlProgram.withDefines(GlProgram.source("depth.fsh"), qd));
			prefilterProg = GlProgram.create("bloom_prefilter", vs, GlProgram.withDefines(GlProgram.source("bloom_prefilter.fsh"), qd));
			downProg = GlProgram.create("bloom_down", vs, GlProgram.withDefines(GlProgram.source("bloom_down.fsh"), qd));
			upProg = GlProgram.create("bloom_up", vs, GlProgram.withDefines(GlProgram.source("bloom_up.fsh"), qd));
			compositeSource = GlProgram.withDefines(GlProgram.source("composite.fsh"), qd);
			compositeProg = GlProgram.create("composite", vs, compositeSource);
			fullscreenSource = vs;
			clearCompositeVariants();
			raysProg = GlProgram.create("rays", vs, GlProgram.withDefines(GlProgram.source("rays.fsh"), qd));
			copyProg = GlProgram.create("depthcopy", vs, GlProgram.withDefines(GlProgram.source("depthcopy.fsh"), qd));
			cloudProg = GlProgram.create("clouds", vs, GlProgram.withDefines(GlProgram.source("clouds.fsh"), qd));
			vlightProg = GlProgram.create("vlight", vs, GlProgram.withDefines(GlProgram.source("vlight.fsh"), qd));
			taaProg = GlProgram.create("taa", vs, GlProgram.withDefines(GlProgram.source("taa.fsh"), qd));
			sharpenProg = GlProgram.create("sharpen", vs, GlProgram.withDefines(GlProgram.source("sharpen.fsh"), qd));
			if (vao == 0) vao = GL30.glGenVertexArrays();
			if (mainFbo == 0) mainFbo = GL30.glGenFramebuffers();
			builtQuality = q;
			Nitrogenium.LOGGER.info("[Nitrogenium] Built-in shaders compiled (quality {})", q);
		} catch (Throwable t) {
			// nothing half-built stays behind: the vanilla image is shown and the reason in the options
			releasePrograms();
			failure = t.getMessage() == null ? t.toString() : t.getMessage();
			Nitrogenium.LOGGER.error("[Nitrogenium] Built-in shaders disabled: {}", failure);
			dev.nitrogenium.core.Faults.report("shaders");
		}
	}

	/** Deletes every program (variants included); the next use builds them again. */
	private static void releasePrograms() {
		GlProgram[] all = {depthProg, prefilterProg, downProg, upProg, compositeProg, raysProg, copyProg, cloudProg, vlightProg, taaProg, sharpenProg};
		for (GlProgram p : all) {
			if (p != null) p.delete();
		}
		depthProg = prefilterProg = downProg = upProg = compositeProg = raysProg = copyProg = cloudProg = vlightProg = taaProg = sharpenProg = null;
		clearCompositeVariants();
		compositeSource = null;
		builtQuality = -1;
		initialized = false;
	}

	/** Programs exist and match the preset's quality; rebuilt once when the preset changed. */
	private static boolean ensurePrograms() {
		if (initialized && failure == null && builtQuality != quality(settings())) releasePrograms();
		if (!initialized) init();
		return failure == null;
	}

	/** Every GL object of the chain: programs, targets, VAO, FBO, the shadow map. */
	private static void releaseAll() {
		releasePrograms();
		for (Target t : new Target[]{depthTarget, outTarget, raysTarget, solidDepth, cloudTarget, vlightTarget, finalDepth, history[0], history[1]}) {
			t.delete();
		}
		releaseBloom();
		hasHistory = false;
		prevFwdValid = false;
		if (vao != 0) GL30.glDeleteVertexArrays(vao);
		if (mainFbo != 0) GL30.glDeleteFramebuffers(mainFbo);
		vao = 0;
		mainFbo = 0;
		dev.nitrogenium.render.region.ShadowRenderer.releaseMap();
	}

	private static void releaseBloom() {
		for (Target t : down) t.delete();
		for (Target t : up) t.delete();
		down = new Target[0];
		up = new Target[0];
	}

	/**
	 * Frees the buffers of effects whose setting is off (VRAM on phones is shared with the system).
	 * Only settings count, not momentary state: sun rays that fade with the sun keep their buffer.
	 */
	private static void releaseUnused(ShaderSettings s) {
		if (!s.sunRays) raysTarget.delete();
		if (!s.clouds) cloudTarget.delete();
		if (!s.volumetricLight || !s.shadows) vlightTarget.delete();
		if (!s.bloom && down.length > 0) releaseBloom();
		if (!s.taa) {
			history[0].delete();
			history[1].delete();
			hasHistory = false;
		}
		if (!s.reflections) solidDepth.delete();
		if (!s.reflections && !s.taa) finalDepth.delete();
		if (!s.shadows) dev.nitrogenium.render.region.ShadowRenderer.releaseMap();
	}

	// ---------------------------------------------------------------- GL state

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
	static void markCapsChanged() {
		capsChanged = true;
	}

	/**
	 * Saves the GL state the passes touch, then sets {@link #baseline()}. Only texture units
	 * {@code 0..units-1} are saved: each glGet can make a threaded mobile driver or a GL translator
	 * wait for its command queue, so a pass that binds one texture saves one unit (about 20 queries
	 * instead of 50). The passes must not bind textures outside that range; {@link Target#ensure}
	 * binds on the active unit, which is unit 0 after this.
	 */
	static void save(int units) {
		save(units, false);
	}

	/**
	 * @param insidePass between two draws of an open Blaze3D render pass: the pass has bound its vertex
	 *                   array, samplers and viewport already and will not do it again, and the cache does
	 *                   not hold them, so they are read from the driver
	 */
	private static void save(int units, boolean insidePass) {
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
		s.arrayBuffer = GL11.glGetInteger(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER_BINDING);
		s.depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
		s.clearDepth = GL11.glGetFloat(GL11.GL_DEPTH_CLEAR_VALUE);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			ByteBuffer b = stack.malloc(16);
			GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, b);
			for (int i = 0; i < 4; i++) s.colorMask[i] = b.get(i) != 0;
		}
	}

	/** State every full-screen pass expects; also re-established after the shadow pass. No queries. */
	private static void baseline() {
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
	static void restore() {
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
		org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER, s.arrayBuffer);
	}

	private static void toggle(int cap, boolean on) {
		if (on) GL11.glEnable(cap);
		else GL11.glDisable(cap);
	}

	static void bindTex(int unit, int tex) {
		GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
		activeUnit = unit;
		touchedUnits |= 1 << unit;
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
	}

	private static void draw() {
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
	}

	private static void fail(String what, Throwable t) {
		failure = what + ": " + (t.getMessage() == null ? t.toString() : t.getMessage());
		Nitrogenium.LOGGER.error("[Nitrogenium] Built-in shaders disabled ({})", what, t);
		dev.nitrogenium.core.Faults.report("shaders");
	}

	// ---------------------------------------------------------------- hooks

	/**
	 * Right after {@code WorldRenderer.render}: the framebuffer holds the world (no hand yet).
	 * Captures fog color and builds the distance/height texture.
	 */
	public static void afterWorld(Minecraft client, Matrix4f[] matrices, Vector4f fog) {
		depthValid = false;
		finalValid = false;
		EntityCapture.end();
		if (!active()) return;
		if (fog != null) {
			fogColor[0] = fog.x;
			fogColor[1] = fog.y;
			fogColor[2] = fog.z;
			fogCaptured = true;
		}
		ShaderSettings s = settings();
		Matrix4f proj = null, viewRot = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (viewRot == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) viewRot = m;
		}
		if (proj == null) return;
		if (viewRot == null) viewRot = IDENTITY;
		proj = dev.nitrogenium.compat.DepthConvention.classic(proj, CLASSIC_PROJ);
		SCRATCH.set(proj).invert().get(invProj);
		SCRATCH.set(viewRot).invert().get(invViewRot);
		SCRATCH.set(proj).mul(viewRot).get(viewProj);
		computeRay();
		updateSun(client, proj, viewRot);
		if (!needsDepth(s) && !solidValid) return;
		if (!ensurePrograms()) return;

		RenderTarget fb = client.gameRenderer.mainRenderTarget();
		if (fb.getDepthTexture() == null) return;
		shadowsValid = false;
		far = Math.max(32f, client.options.getEffectiveRenderDistance() * 16f);
		camY = (float) client.gameRenderer.mainCamera().position().y;
		// shadow map and depth pass share one save/restore; both use texture unit 0 only
		save(1);
		try {
			if (s.shadows && lightStrength > 0.01f) {
				// the shadow pass enables depth test and polygon offset and masks colour; if it throws,
				// baseline() below never runs and restore() must set every cap
				capsChanged = true;
				shadowsValid = dev.nitrogenium.render.region.ShadowRenderer.render(client, lightDir, s.shadowResolution.size,
						(float) s.shadowDistance, s.shadowInterval, s.shadowLeaves,
						s.entityShadows ? EntityCapture.data() : null, s.entityShadows ? EntityCapture.vertexCount() : 0);
				baseline(); // the shadow pass leaves depth test, polygon offset and its own VAO set
			}
			if (solidValid || Taa.active()) {
				copyDepth(fb, finalDepth);
				finalValid = true;
			}
			depthTarget.ensure(fb.width, fb.height);
			depthTarget.bindAsOutput();
			GL20.glUseProgram(depthProg.id);
			bindTex(0, ((GlTexture) fb.getDepthTexture()).glId());
			depthProg.set("DepthTex", 0);
			depthProg.set("InvProj", invProj);
			depthProg.set("InvViewRot", invViewRot);
			depthProg.set("Far", far);
			draw();
			depthValid = true;
		} catch (Throwable t) {
			fail("depth pass", t);
		} finally {
			restore();
		}
	}

	/** End of {@code renderWorld}: world and hand are in the main framebuffer at full size. */
	public static void endWorld(Minecraft client) {
		if (!active()) {
			depthValid = false;
			// switched off (or replaced by a shader pack): give the GPU memory back
			if (initialized || vao != 0) {
				try {
					releaseAll();
				} catch (Throwable t) {
					Nitrogenium.LOGGER.debug("[Nitrogenium] release failed", t);
				}
			}
			return;
		}
		releaseUnused(settings());
		if (!ensurePrograms()) return;
		long t0 = System.nanoTime();
		ShaderSettings s = settings();
		boolean reduced = reduced();
		RenderTarget fb = client.gameRenderer.mainRenderTarget();
		int w = fb.width, h = fb.height;
		int scene = ((GlTexture) fb.getColorTexture()).glId();
		save(UNITS);
		try {
			boolean bloom = s.bloom && s.bloomIntensity > 0 && !reduced;
			int bloomTex = 0;
			if (bloom) bloomTex = buildBloom(s, scene, w, h);

			boolean rays = s.sunRays && s.sunRaysIntensity > 0 && depthValid && sunVisible > 0.01f && !reduced;
			if (rays) {
				raysTarget.ensure(Math.max(1, w / 2), Math.max(1, h / 2));
				raysTarget.bindAsOutput();
				GL20.glUseProgram(raysProg.id);
				bindTex(0, scene);
				bindTex(1, depthTarget.tex);
				raysProg.set("Scene", 0);
				raysProg.set("DepthInfo", 1);
				raysProg.set("SunPos", sunX, sunY);
				raysProg.set("Length", (float) s.sunRaysLength);
				draw();
			}

			// volumetric clouds (half resolution)
			boolean clouds = cloudsActive();
			if (clouds) {
				cloudTarget.ensure(Math.max(1, w / 2), Math.max(1, h / 2));
				cloudTarget.bindAsOutput();
				GlProgram cp = cloudProg;
				GL20.glUseProgram(cp.id);
				bindTex(0, depthValid ? depthTarget.tex : 0);
				cp.set("DepthInfo", 0);
				cp.set("UseDepth", depthValid ? 1 : 0);
				setRay(cp);
				var cpos = client.gameRenderer.mainCamera().position();
				cp.set("CamPos", (float) (cpos.x % 65536.0), (float) cpos.y, (float) (cpos.z % 65536.0));
				cp.set("Far", far);
				cp.set("CloudBase", (float) s.cloudHeight);
				cp.set("CloudThickness", (float) s.cloudThickness);
				cp.set("Coverage", (float) (s.cloudCoverage + (client.level != null ? client.level.getRainLevel(1f) * 0.35f : 0f)));
				cp.set("Density", (float) s.cloudDensity);
				cp.set("Time", (float) ((System.nanoTime() - START) / 1e9 * s.cloudSpeed));
				cp.set("Steps", reduced ? Math.max(8, s.cloudSteps / 2) : s.cloudSteps);
				cp.set("LightDir", lightDir.x, lightDir.y, lightDir.z);
				cp.set("SunColor", sunColor[0], sunColor[1], sunColor[2]);
				cp.set("SunStrength", lightStrength);
				cp.set("SkyColor", fogColor[0], fogColor[1], fogColor[2]);
				computeZenith();
				cp.set("SkyZenith", zenith[0], zenith[1], zenith[2]);
				cp.set("Rain", client.level != null ? client.level.getRainLevel(1f) : 0f);
				draw();
			}
			// volumetric light through the shadow map (half resolution)
			boolean vlight = s.volumetricLight && s.volumetricStrength > 0 && shadowsValid && depthValid && !reduced;
			if (vlight) {
				vlightTarget.ensure(Math.max(1, w / 2), Math.max(1, h / 2));
				vlightTarget.bindAsOutput();
				GlProgram vp = vlightProg;
				GL20.glUseProgram(vp.id);
				bindTex(0, depthTarget.tex);
				bindTex(1, dev.nitrogenium.render.region.ShadowRenderer.texture());
				vp.set("DepthInfo", 0);
				vp.set("ShadowMap", 1);
				setRay(vp);
				vp.set("ShadowMat", dev.nitrogenium.render.region.ShadowRenderer.matrix().get(shadowMat));
				var vcam = client.gameRenderer.mainCamera().position();
				vp.set("CamRel", (float) (vcam.x - dev.nitrogenium.render.region.ShadowRenderer.originX()),
						(float) (vcam.y - dev.nitrogenium.render.region.ShadowRenderer.originY()),
						(float) (vcam.z - dev.nitrogenium.render.region.ShadowRenderer.originZ()));
				vp.set("LightDir", lightDir.x, lightDir.y, lightDir.z);
				vp.set("Far", far);
				vp.set("MaxDist", (float) Math.min(s.shadowDistance, far));
				vp.set("Steps", s.volumetricSteps);
				draw();
			}
			boolean refl = solidValid && finalValid && depthValid;
			boolean shadows = shadowsValid && depthValid;
			boolean handMask = depthValid && fb.getDepthTexture() != null;
			boolean sharpen = !reduced && s.sharpen > 0;
			boolean aberration = !reduced && s.chromaticAberration > 0;
			boolean outline = depthValid && s.outline > 0;
			boolean fog = depthValid && s.fog && s.fogDensity > 0;
			int features = (bloomTex != 0 ? F_BLOOM : 0) | (depthValid ? F_DEPTH : 0) | (rays ? F_RAYS : 0)
					| (shadows ? F_SHADOWS : 0) | (refl ? F_REFLECTIONS : 0) | (clouds ? F_CLOUDS : 0)
					| (vlight ? F_VLIGHT : 0) | (handMask ? F_HAND : 0) | (sharpen ? F_SHARPEN : 0)
					| (aberration ? F_ABERRATION : 0) | (outline ? F_OUTLINE : 0) | (fog ? F_FOG : 0);
			GlProgram p = compositeFor(features);
			outTarget.ensure(w, h);
			outTarget.bindAsOutput();
			GL20.glUseProgram(p.id);
			bindTex(7, clouds ? cloudTarget.tex : 0);
			bindTex(8, vlight ? vlightTarget.tex : 0);
			p.set("Clouds", 7);
			p.set("UseClouds", clouds ? 1 : 0);
			p.set("VLight", 8);
			p.set("UseVLight", vlight ? 1 : 0);
			p.set("VLightStrength", (float) (s.volumetricStrength * lightStrength));
			bindTex(0, scene);
			bindTex(1, bloomTex);
			bindTex(2, depthValid ? depthTarget.tex : 0);
			bindTex(3, rays ? raysTarget.tex : 0);

			bindTex(5, refl ? solidDepth.tex : 0);
			bindTex(6, refl ? finalDepth.tex : 0);
			p.set("SolidDepth", 5);
			p.set("FinalDepth", 6);
			p.set("UseReflections", refl ? 1 : 0);
			if (refl) {
				var camPos = client.gameRenderer.mainCamera().position();
				p.set("ReflectStrength", (float) s.reflectionStrength);
				p.set("ReflectSteps", s.reflectionSteps);
				p.set("ViewProj", viewProj);
				p.set("CameraWorld", (float) (camPos.x % 4096.0), (float) camPos.y, (float) (camPos.z % 4096.0));
				p.set("WaterTime", (System.nanoTime() % 1_000_000_000_000L) / 1e9f);
			}
			bindTex(4, shadows ? dev.nitrogenium.render.region.ShadowRenderer.texture() : 0);
			p.set("ShadowMap", 4);
			p.set("UseShadows", shadows ? 1 : 0);
			if (shadows) {
				var cam = client.gameRenderer.mainCamera().position();
				p.set("ShadowMat", dev.nitrogenium.render.region.ShadowRenderer.matrix().get(shadowMat));
				p.set("CamRel", (float) (cam.x - dev.nitrogenium.render.region.ShadowRenderer.originX()),
						(float) (cam.y - dev.nitrogenium.render.region.ShadowRenderer.originY()),
						(float) (cam.z - dev.nitrogenium.render.region.ShadowRenderer.originZ()));
				p.set("LightDir", lightDir.x, lightDir.y, lightDir.z);
				p.set("ShadowStrength", (float) (s.shadowStrength * lightStrength));
				p.set("ShadowSoftness", (float) s.shadowSoftness);
				p.set("ShadowDistance", (float) s.shadowDistance);
				p.set("ShadowTexel", 1f / s.shadowResolution.size);
			}
			p.set("Rays", 3);
			p.set("UseRays", rays ? 1 : 0);
			p.set("Scene", 0);
			p.set("Bloom", 1);
			p.set("DepthInfo", 2);
			p.set("UseBloom", bloomTex != 0 ? 1 : 0);
			p.set("UseDepth", depthValid ? 1 : 0);
			p.set("Time", (System.nanoTime() % 100_000_000_000L) / 1e9f);
			bindTex(9, handMask ? ((GlTexture) fb.getDepthTexture()).glId() : 0);
			p.set("HandDepth", 9);
			p.set("UseHand", handMask ? 1 : 0);
			p.set("UseSharpen", sharpen ? 1 : 0);
			p.set("UseAberration", aberration ? 1 : 0);
			p.set("UseOutline", outline ? 1 : 0);
			p.set("UseFog", fog ? 1 : 0);
			setRay(p);
			setSky(p, client);
			setLook(p, s, reduced);
			draw();

			// temporal anti-aliasing
			int resultFbo = outTarget.fbo;
			var camNow = client.gameRenderer.mainCamera().position();
			// view direction at the screen centre, from the corner rays of this frame
			float fwdX = rayBase[0] + 0.5f * (rayDx[0] + rayDy[0]);
			float fwdY = rayBase[1] + 0.5f * (rayDx[1] + rayDy[1]);
			float fwdZ = rayBase[2] + 0.5f * (rayDx[2] + rayDy[2]);
			float fwdLen = (float) Math.sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ);
			if (fwdLen > 1e-6f) {
				fwdX /= fwdLen;
				fwdY /= fwdLen;
				fwdZ /= fwdLen;
			}
			if (Taa.active() && depthValid && finalValid) {
				Target cur = history[historyIndex ^ 1], prev = history[historyIndex];
				if (cur.w != w || cur.h != h || prev.w != w || prev.h != h) hasHistory = false;
				cur.ensure(w, h);
				prev.ensure(w, h);
				double dx = camNow.x - prevCamX, dy = camNow.y - prevCamY, dz = camNow.z - prevCamZ;
				// teleport, respawn, ender pearl: nothing of the last frame is where it was
				if (dx * dx + dy * dy + dz * dz > 64) hasHistory = false;
				int worldId = client.level == null ? 0 : System.identityHashCode(client.level);
				if (worldId != historyWorld) {
					hasHistory = false;
					historyWorld = worldId;
				}
				// a flick of the mouse: reprojection would only find the screen border and smear it
				if (prevFwdValid && fwdX * prevFwdX + fwdY * prevFwdY + fwdZ * prevFwdZ < TAA_TURN_RESET_COS) hasHistory = false;
				cur.bindAsOutput();
				GlProgram tp = taaProg;
				GL20.glUseProgram(tp.id);
				bindTex(0, outTarget.tex);
				bindTex(1, prev.tex);
				bindTex(2, depthTarget.tex);
				bindTex(3, ((GlTexture) fb.getDepthTexture()).glId());
				bindTex(4, finalDepth.tex);
				tp.set("Current", 0);
				tp.set("History", 1);
				tp.set("DepthInfo", 2);
				tp.set("HandDepth", 3);
				tp.set("FinalDepth", 4);
				setRay(tp);
				tp.set("Time", (System.nanoTime() % 100_000_000_000L) / 1e9f);
				tp.set("PrevViewProj", prevViewProj);
				tp.set("CamDelta", (float) dx, (float) dy, (float) dz);
				tp.set("Far", far);
				tp.set("HasHistory", hasHistory ? 1 : 0);
				// the history is the resolved image: undo the jitter difference of the two frames' matrices
				float jx = Taa.jitterX(), jy = Taa.jitterY();
				tp.set("JitterDelta", hasHistory ? (jx - prevJitterX) / w : 0f, hasHistory ? (jy - prevJitterY) / h : 0f);
				draw();
				prevJitterX = jx;
				prevJitterY = jy;
				historyIndex ^= 1;
				hasHistory = true;
				if (s.taaSharpness > 0.001 && sharpenProg != null) {
					// sharpened on the way into the game's framebuffer only, never into the history
					GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, mainFbo);
					GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, scene, 0);
					GL11.glViewport(0, 0, w, h);
					discardColor();
					GL20.glUseProgram(sharpenProg.id);
					bindTex(0, cur.tex);
					sharpenProg.set("Src", 0);
					sharpenProg.set("Sharpness", (float) s.taaSharpness);
					draw();
					resultFbo = 0;
				} else {
					resultFbo = cur.fbo;
				}
			} else {
				hasHistory = false;
			}
			System.arraycopy(viewProj, 0, prevViewProj, 0, 16);
			prevCamX = camNow.x;
			prevCamY = camNow.y;
			prevCamZ = camNow.z;
			prevFwdValid = fwdLen > 1e-6f;
			prevFwdX = fwdX;
			prevFwdY = fwdY;
			prevFwdZ = fwdZ;

			// copy back into the main color texture (already done by the TAA sharpening pass: resultFbo 0)
			if (resultFbo != 0) {
				GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, resultFbo);
				GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, mainFbo);
				GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, scene, 0);
				GL30.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
			}
		} catch (Throwable t) {
			fail("composite", t);
		} finally {
			restore();
			depthValid = false;
			solidValid = false;
			finalValid = false;
		}
		lastPassMs = (System.nanoTime() - t0) / 1e6f;
	}

	private static int buildBloom(ShaderSettings s, int scene, int w, int h) {
		int levels = s.bloomRadius;
		int bw = Math.max(1, w / 2), bh = Math.max(1, h / 2);
		int count = 0;
		for (int i = 0, lw = bw, lh = bh; i < levels && lw >= 4 && lh >= 4; i++, lw /= 2, lh /= 2) count++;
		if (count == 0) return 0;
		if (down.length != count) {
			releaseBloom(); // the old levels' textures and framebuffers, not just the array
			down = new Target[count];
			up = new Target[count];
			for (int i = 0; i < count; i++) {
				down[i] = new Target(true);
				up[i] = new Target(true);
			}
		}
		for (int i = 0, lw = bw, lh = bh; i < count; i++, lw = Math.max(1, lw / 2), lh = Math.max(1, lh / 2)) {
			down[i].ensure(lw, lh);
			up[i].ensure(lw, lh);
		}

		// bright pass at half resolution
		down[0].bindAsOutput();
		GL20.glUseProgram(prefilterProg.id);
		bindTex(0, scene);
		prefilterProg.set("Scene", 0);
		prefilterProg.set("Threshold", (float) s.bloomThreshold);
		prefilterProg.set("Knee", (float) Math.max(0.01, s.bloomSoftness * 0.5));
		draw();

		GL20.glUseProgram(downProg.id);
		downProg.set("Src", 0);
		for (int i = 1; i < count; i++) {
			down[i].bindAsOutput();
			bindTex(0, down[i - 1].tex);
			downProg.set("Texel", 1f / down[i - 1].w, 1f / down[i - 1].h);
			draw();
		}

		GL20.glUseProgram(upProg.id);
		upProg.set("Src", 0);
		upProg.set("Base", 1);
		upProg.set("Spread", (float) (0.75 + s.bloomSoftness));
		Target lower = down[count - 1];
		for (int i = count - 2; i >= 0; i--) {
			up[i].bindAsOutput();
			bindTex(0, lower.tex);
			bindTex(1, down[i].tex);
			upProg.set("Texel", 1f / lower.w, 1f / lower.h);
			draw();
			lower = up[i];
		}
		return lower.tex;
	}

	private static final float[] zenith = new float[3];

	// view ray at uv (0,0), and its change per unit uv in x and y (see rayAt in common.glsl)
	private static final float[] rayBase = new float[3], rayDx = new float[3], rayDy = new float[3];
	private static final Vector4f RAY = new Vector4f();
	private static final Matrix4f RAY_M = new Matrix4f();

	private static void computeRay() {
		rayCorner(0f, 0f, rayBase);
		rayCorner(1f, 0f, rayDx);
		rayCorner(0f, 1f, rayDy);
		for (int i = 0; i < 3; i++) {
			rayDx[i] -= rayBase[i];
			rayDy[i] -= rayBase[i];
		}
	}

	/** What the shaders' old per-pixel viewDir computed before normalising: far-plane point, rotated to world. */
	private static void rayCorner(float u, float v, float[] out) {
		RAY_M.set(invProj).transform(RAY.set(u * 2f - 1f, v * 2f - 1f, 1f, 1f));
		float w = Math.abs(RAY.w) > 1e-12f ? RAY.w : 1e-12f;
		RAY.set(RAY.x / w, RAY.y / w, RAY.z / w, 0f);
		RAY_M.set(invViewRot).transform(RAY);
		out[0] = RAY.x;
		out[1] = RAY.y;
		out[2] = RAY.z;
	}

	private static void setRay(GlProgram p) {
		p.set("RayBase", rayBase[0], rayBase[1], rayBase[2]);
		p.set("RayDX", rayDx[0], rayDx[1], rayDx[2]);
		p.set("RayDY", rayDy[0], rayDy[1], rayDy[2]);
	}

	/** Deep zenith colour derived from the horizon (fog) colour, so both always match. */
	private static void computeZenith() {
		float r = fogColor[0] * 0.42f, g = fogColor[1] * 0.64f, b = fogColor[2];
		float lf = 0.2126f * fogColor[0] + 0.7152f * fogColor[1] + 0.0722f * fogColor[2];
		float lz = 0.2126f * r + 0.7152f * g + 0.0722f * b;
		float k = lz > 1e-4f ? lf * 0.7f / lz : 0f;
		zenith[0] = Math.min(1f, r * k);
		zenith[1] = Math.min(1f, g * k);
		zenith[2] = Math.min(1f, b * k);
	}

	/** Daytime sky drawn in the composite pass (overworld, sun up, clear weather, camera in air). */
	private static void setSky(GlProgram p, Minecraft client) {
		computeZenith();
		float proc = 0f, rain = 0f, night = 0f;
		if (client.level != null && client.level.dimension() == net.minecraft.world.level.Level.OVERWORLD
				&& client.gameRenderer.mainCamera().getFogType() == net.minecraft.world.level.material.FogType.NONE
				&& fogCaptured) {
			rain = client.level.getRainLevel(1f);
			if (SunState.moon) {
				// drawn night sky fades in as the moon rises; the game's stars and moon are kept on top
				night = smooth(0.0f, 0.25f, SunState.DIR.y) * (1f - rain);
			} else {
				proc = smooth(-0.07f, 0.05f, SunState.DIR.y) * (1f - rain);
			}
			var player = client.player;
			if (player != null && (player.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS)
					|| player.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS))) {
				proc = 0f;
				night = 0f;
			}
		}
		int dimension = 3;
		float camSky = 1f;
		if (client.level != null) {
			var key = client.level.dimension();
			dimension = key == net.minecraft.world.level.Level.OVERWORLD ? 0 : key == net.minecraft.world.level.Level.NETHER ? 1
					: key == net.minecraft.world.level.Level.END ? 2 : 3;
			var bp = net.minecraft.core.BlockPos.containing(client.gameRenderer.mainCamera().position());
			// -1: the dimension has no sky light (Nether, End), so the shader must not treat it as a cave
			camSky = client.level.dimensionType().hasSkyLight()
					? client.level.getBrightness(net.minecraft.world.level.LightLayer.SKY, bp) / 15f : -1f;
		}
		p.set("ProcSky", proc);
		p.set("NightSky", night);
		p.set("Dimension", dimension);
		p.set("CamSkyLight", camSky);
		p.set("SkyZenith", zenith[0], zenith[1], zenith[2]);
		p.set("SkyHorizon", fogColor[0], fogColor[1], fogColor[2]);
		p.set("DaySun", SunState.moon ? 0f : SunState.strength);
		p.set("Rain", rain);
		p.set("LightDir", lightDir.x, lightDir.y, lightDir.z);
	}

	private static void setLook(GlProgram p, ShaderSettings s, boolean reduced) {
		p.set("TonemapMode", s.tonemap.ordinal());
		p.set("Exposure", (float) s.exposure);
		p.set("WhitePoint", (float) s.whitePoint);
		p.set("Brightness", (float) s.brightness);
		p.set("Contrast", (float) s.contrast);
		p.set("Saturation", (float) s.saturation);
		p.set("Vibrance", (float) s.vibrance);
		p.set("Gamma", (float) s.gamma);
		float t = (float) s.temperature, g = (float) s.tint;
		float r = 1f + 0.12f * t, gr = 1f - 0.08f * g, b = 1f - 0.18f * t;
		float norm = 0.2126f * r + 0.7152f * gr + 0.0722f * b;
		p.set("WhiteBalance", r / norm, gr / norm, b / norm);
		float[] sc = toneColor(s.shadowHue, SHADOW_TONE);
		float[] hc = toneColor(s.highlightHue, HIGHLIGHT_TONE);
		p.set("ShadowColor", sc[0], sc[1], sc[2]);
		p.set("ShadowTone", (float) s.shadowTone);
		p.set("HighlightColor", hc[0], hc[1], hc[2]);
		p.set("HighlightTone", (float) s.highlightTone);
		p.set("BloomIntensity", (float) s.bloomIntensity);

		p.set("FogDensity", s.fog ? (float) s.fogDensity : 0f);
		p.set("FogStart", (float) s.fogStart);
		p.set("FogHeight", (float) s.fogHeight);
		p.set("FogSky", (float) s.fogSky);
		float[] fc;
		if (s.fogColorMode == ShaderSettings.FogColorMode.CUSTOM || !fogCaptured) {
			fc = hsv(s.fogHue, s.fogSaturation, s.fogBrightness, FOG_CUSTOM);
		} else {
			fc = fogColor;
		}
		p.set("FogColor", fc[0], fc[1], fc[2]);
		p.set("CameraY", camY);
		p.set("Far", far);

		p.set("Vignette", (float) s.vignette);
		p.set("VignetteRadius", (float) s.vignetteRadius);
		p.set("VignetteSoftness", (float) s.vignetteSoftness);
		p.set("Sharpen", reduced ? 0f : (float) s.sharpen);
		p.set("Aberration", reduced ? 0f : (float) s.chromaticAberration);
		p.set("Grain", reduced ? 0f : (float) s.filmGrain);
		p.set("Outline", (float) s.outline);
		p.set("RaysIntensity", (float) s.sunRaysIntensity);
		p.set("SunColor", sunColor[0], sunColor[1], sunColor[2]);
		p.set("SunPos", sunX, sunY);
		p.set("SunVisible", sunVisible);
		p.set("SunGlow", (float) s.sunGlow);
		p.set("SkyEnhance", (float) s.skyEnhance);
		p.set("InvProj", invProj);
		p.set("OutlineThickness", (float) s.outlineThickness);
	}

	/**
	 * Sun (or moon at night) position on screen, color and strength. Overworld only; rain dims it.
	 */
	private static void updateSun(Minecraft client, Matrix4f proj, Matrix4f viewRot) {
		sunVisible = 0f;
		lightStrength = SunState.strength;
		if (lightStrength <= 0.001f) return;
		lightDir.set(SunState.DIR);
		float dx = SunState.DIR.x, dy = SunState.DIR.y, dz = SunState.DIR.z;
		org.joml.Vector4f clip = SUN_CLIP.set(dx * 100f, dy * 100f, dz * 100f, 1f);
		viewRot.transform(clip);
		clip.w = 1f;
		proj.transform(clip);
		if (clip.w <= 1e-4f) return;
		sunX = clip.x / clip.w * 0.5f + 0.5f;
		sunY = clip.y / clip.w * 0.5f + 0.5f;
		float off = Math.max(Math.max(-sunX, sunX - 1f), Math.max(-sunY, sunY - 1f));
		sunVisible = lightStrength * (1f - smooth(0.0f, 0.6f, off));
		if (SunState.moon) {
			sunColor[0] = 0.55f;
			sunColor[1] = 0.65f;
			sunColor[2] = 0.9f;
		} else {
			float warm = 1f - smooth(0.05f, 0.45f, dy);
			sunColor[0] = 1f;
			sunColor[1] = 0.93f - 0.4f * warm;
			sunColor[2] = 0.82f - 0.6f * warm;
		}
	}

	private static float smooth(float a, float b, float x) {
		float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
		return t * t * (3f - 2f * t);
	}

	/** Multiplier used to tint water: white blended towards the hue. */
	public static float[] tintMultiplier(double hue, double strength) {
		float[] c = hsv(hue, 0.7, 1.0);
		float l = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2];
		float k = 1f / Math.max(l, 1e-3f);
		float st = (float) strength;
		return new float[]{1f + (c[0] * k - 1f) * st, 1f + (c[1] * k - 1f) * st, 1f + (c[2] * k - 1f) * st};
	}

	// per-frame scratch for setLook/updateSun (render thread only, never handed out)
	private static final float[] SHADOW_TONE = new float[3], HIGHLIGHT_TONE = new float[3], FOG_CUSTOM = new float[3];
	private static final org.joml.Vector4f SUN_CLIP = new org.joml.Vector4f();

	/** Split-toning color with luma 0.5, so multiplying by 2 keeps brightness; written into {@code out}. */
	private static float[] toneColor(double hue, float[] out) {
		float[] c = hsv(hue, 0.6, 1.0, out);
		float l = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2];
		float k = 0.5f / Math.max(l, 1e-3f);
		c[0] *= k;
		c[1] *= k;
		c[2] *= k;
		return c;
	}

	static float[] hsv(double hue, double sat, double val) {
		return hsv(hue, sat, val, new float[3]);
	}

	/** HSV to RGB into {@code out} (returned). */
	static float[] hsv(double hue, double sat, double val, float[] out) {
		double h = ((hue % 360) + 360) % 360 / 60.0;
		double c = val * sat;
		double x = c * (1 - Math.abs(h % 2 - 1));
		double m = val - c;
		double r, g, b;
		if (h < 1) { r = c; g = x; b = 0; }
		else if (h < 2) { r = x; g = c; b = 0; }
		else if (h < 3) { r = 0; g = c; b = x; }
		else if (h < 4) { r = 0; g = x; b = c; }
		else if (h < 5) { r = x; g = 0; b = c; }
		else { r = c; g = 0; b = x; }
		out[0] = (float) (r + m);
		out[1] = (float) (g + m);
		out[2] = (float) (b + m);
		return out;
	}

	/** Lets the user retry after a failure (e.g. after a driver update or pack change). */
	public static void resetFailure() {
		try {
			releaseAll();
		} catch (Throwable t) {
			Nitrogenium.LOGGER.debug("[Nitrogenium] release failed", t);
		}
		failure = null;
		initialized = false;
	}
}
