package dev.nitrogenium.render.scale;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.UpscaleFilter;
import dev.nitrogenium.governor.NitrogeniumRuntime;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Renders the 3D world at a lower resolution while the HUD, chat and menus stay at the native one.
 * <p>
 * While {@code GameRenderer.renderWorld} runs, {@link Minecraft#getMainRenderTarget()} returns a
 * smaller framebuffer, so the world and every transient target derived from it (Fabulous layers,
 * clouds, weather, entity outlines) are rendered at the reduced size; viewports follow the target
 * size. When the world pass ends, the image is stretched onto the real framebuffer (a clamped bicubic
 * shader for the smooth filter, a {@code glBlitFramebuffer} for nearest or as the fallback) and the
 * GUI is drawn over it at full resolution.
 */
public final class RenderScaler {
	private static final double MIN_SCALE = 0.25;

	@Nullable
	private static TextureTarget target;
	private static boolean active;
	private static int readFbo;
	private static int drawFbo;
	private static boolean failed;

	private RenderScaler() {
	}

	/** Scale the world should use this frame. */
	public static double wantedScale() {
		if (!dev.nitrogenium.compat.Compat.renderScaleAllowed()) return 1.0;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		double scale = cfg.renderScale;
		if (cfg.dynamicResolution && cfg.governorEnabled) {
			scale = Math.min(scale, NitrogeniumRuntime.requestedRenderScale());
		}
		return Math.max(MIN_SCALE, Math.min(1.0, scale));
	}

	/** Called at the start of {@code GameRenderer.renderWorld}, before anything reads the framebuffer. */
	public static void beginWorld(Minecraft client) {
		active = false;
		double scale = failed ? 1.0 : wantedScale();
		if (scale >= 0.999) {
			NitrogeniumRuntime.reportActiveRenderScale(1.0);
			return;
		}
		RenderTarget main = client.gameRenderer.mainRenderTarget();
		int w = Math.max(1, (int) Math.round(main.width * scale));
		int h = Math.max(1, (int) Math.round(main.height * scale));
		try {
			// same color format as the real main target (26.2 no longer uses plain RGBA8 there)
			com.mojang.blaze3d.GpuFormat format = main.getColorTexture().getFormat();
			if (target != null && target.getColorTexture().getFormat() != format) {
				target.destroyBuffers();
				target = null;
			}
			if (target == null) {
				target = new TextureTarget("Nitrogenium scaled world", w, h, true, format);
				Nitrogenium.LOGGER.info("[Nitrogenium] Render scale target {}x{} ({})", w, h, format);
			} else if (target.width != w || target.height != h) {
				target.resize(w, h);
			}
		} catch (Throwable t) {
			disable("could not create the scaled framebuffer", t);
			return;
		}
		try {
			// 26.2 clears the main target in GameRenderer.render, before the world starts, so the
			// scaled target is never cleared by vanilla: clear it the same way (sky blends over it)
			com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
					target.getColorTexture(), client.gameRenderer.gameRenderState.guiRenderState.clearColorOverride,
					target.getDepthTexture(), 1.0);
		} catch (Throwable t) {
			disable("could not clear the scaled framebuffer", t);
			return;
		}
		active = true;
		NitrogeniumRuntime.reportActiveRenderScale((double) w / main.width);
	}

	/** Called when {@code GameRenderer.renderWorld} returns: stretch the world onto the real framebuffer. */
	public static void endWorld(Minecraft client) {
		if (!active) return;
		active = false;
		TextureTarget src = target;
		RenderTarget dst = client.gameRenderer.mainRenderTarget();
		if (src == null) return;
		try {
			int srcTex = ((GlTexture) src.getColorTexture()).glId();
			int dstTex = ((GlTexture) dst.getColorTexture()).glId();
			GlStateManager._disableScissorTest();
			// "Smooth": clamped bicubic in a shader (crisp edges, no halos); falls back to the bilinear
			// blit below if it cannot run. "Pixelated" stays a nearest-neighbour blit.
			if (NitrogeniumConfig.get().upscaleFilter != UpscaleFilter.NEAREST
					&& dev.nitrogenium.render.post.Upscaler.upscale(srcTex, src.width, src.height,
					dstTex, dst.width, dst.height)) {
				GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
				return;
			}
			if (readFbo == 0) {
				readFbo = GL30.glGenFramebuffers();
				drawFbo = GL30.glGenFramebuffers();
			}
			GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
			GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, srcTex, 0);
			GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dstTex, 0);
			int filter = NitrogeniumConfig.get().upscaleFilter == UpscaleFilter.NEAREST ? GL11.GL_NEAREST : GL11.GL_LINEAR;
			GL30.glBlitFramebuffer(0, 0, src.width, src.height,
					0, 0, dst.width, dst.height, GL11.GL_COLOR_BUFFER_BIT, filter);
			GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		} catch (Throwable t) {
			disable("upscaling failed", t);
		}
	}

	/** While the world renders at reduced resolution this replaces the main framebuffer. */
	@Nullable
	public static RenderTarget override() {
		return active ? target : null;
	}

	public static boolean isActive() {
		return active;
	}

	private static void disable(String what, Throwable t) {
		failed = true;
		active = false;
		NitrogeniumRuntime.reportActiveRenderScale(1.0);
		Nitrogenium.LOGGER.error("[Nitrogenium] Render scale disabled: {}", what, t);
	}
}
