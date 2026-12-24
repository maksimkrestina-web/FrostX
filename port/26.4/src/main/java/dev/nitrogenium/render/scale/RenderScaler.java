package dev.nitrogenium.render.scale;

import dev.nitrogenium.render.post.GlStateCache;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.UpscaleFilter;
import dev.nitrogenium.governor.NitrogeniumRuntime;
import dev.nitrogenium.render.light.Lighting;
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
	/** The target holds light for the built-in shaders, not screen colours. */
	private static boolean bright;
	private static int readFbo;
	private static int drawFbo;
	private static boolean failed;

	private RenderScaler() {
	}

	/** Scale the world should use this frame. */
	public static double wantedScale() {
		if (!dev.nitrogenium.compat.GlContext.available() || !dev.nitrogenium.compat.Compat.renderScaleAllowed()) return 1.0;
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
		boolean light = Lighting.prepare(client);
		double scale = failed ? 1.0 : wantedScale();
		if (scale >= 0.999 && !light) {
			NitrogeniumRuntime.reportActiveRenderScale(1.0);
			return;
		}
		RenderTarget main = client.gameRenderer.mainRenderTarget();
		int w = Math.max(1, (int) Math.round(main.width * scale));
		int h = Math.max(1, (int) Math.round(main.height * scale));
		try {
			// the same format as the real main target: the game compares it with what its pipelines were made for
			GpuFormat format = main.getColorTexture().getFormat();
			if (target != null && (bright != light || target.getColorTexture().getFormat() != format)) {
				target.destroyBuffers();
				target = null;
			}
			boolean made = target == null || target.width != w || target.height != h;
			if (target == null) {
				target = new TextureTarget("Nitrogenium world", w, h, format, main.getDepthTexture().getFormat());
				Nitrogenium.LOGGER.info("[Nitrogenium] World target {}x{} ({}{})", w, h, format, light ? ", holds light" : "");
			} else if (made) {
				target.resize(w, h);
			}
			if (made && light) Lighting.makeBright(target);
			bright = light;
		} catch (Throwable t) {
			if (light) Lighting.abort("target of the world", t);
			else disable("could not create the scaled framebuffer", t);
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
		if (bright && Lighting.finish(dst)) {
			GlStateCache.gl()._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
			return;
		}
		try {
			int srcTex = ((GlTexture) src.getColorTexture()).glId();
			int dstTex = ((GlTexture) dst.getColorTexture()).glId();
			GlStateCache.gl()._disableScissorTest();
			// "Smooth": clamped bicubic in a shader (crisp edges, no halos); falls back to the bilinear
			// blit below if it cannot run. "Pixelated" stays a nearest-neighbour blit.
			if (NitrogeniumConfig.get().upscaleFilter != UpscaleFilter.NEAREST
					&& dev.nitrogenium.render.post.Upscaler.upscale(srcTex, src.width, src.height,
					dstTex, dst.width, dst.height)) {
				GlStateCache.gl()._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
				return;
			}
			if (readFbo == 0) {
				readFbo = GL30.glGenFramebuffers();
				drawFbo = GL30.glGenFramebuffers();
			}
			GlStateCache.gl()._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
			GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, srcTex, 0);
			GlStateCache.gl()._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dstTex, 0);
			int filter = NitrogeniumConfig.get().upscaleFilter == UpscaleFilter.NEAREST ? GL11.GL_NEAREST : GL11.GL_LINEAR;
			GL30.glBlitFramebuffer(0, 0, src.width, src.height,
					0, 0, dst.width, dst.height, GL11.GL_COLOR_BUFFER_BIT, filter);
			GlStateCache.gl()._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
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
		dev.nitrogenium.core.Faults.report("render_scale");
	}
}
