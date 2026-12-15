package dev.frostx.render.scale;

import com.mojang.blaze3d.opengl.GlStateManager;
import dev.frostx.FrostX;
import dev.frostx.config.FrostXConfig;
import dev.frostx.config.FrostXConfig.UpscaleFilter;
import dev.frostx.governor.FrostXRuntime;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.texture.GlTexture;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/**
 * Renders the 3D world at a lower resolution while the HUD, chat and menus stay at the native one.
 * <p>
 * While {@code GameRenderer.renderWorld} runs, {@link MinecraftClient#getFramebuffer()} returns a
 * smaller framebuffer, so the world and every transient target derived from it (Fabulous layers,
 * clouds, weather, entity outlines) are rendered at the reduced size; viewports follow the target
 * size. When the world pass ends, the image is stretched onto the real framebuffer with one
 * {@code glBlitFramebuffer} and the GUI is drawn over it at full resolution.
 */
public final class RenderScaler {
	private static final double MIN_SCALE = 0.25;

	@Nullable
	private static SimpleFramebuffer target;
	private static boolean active;
	private static int readFbo;
	private static int drawFbo;
	private static boolean failed;

	private RenderScaler() {
	}

	/** Scale the world should use this frame. */
	public static double wantedScale() {
		FrostXConfig cfg = FrostXConfig.get();
		double scale = cfg.renderScale;
		if (cfg.dynamicResolution && cfg.governorEnabled) {
			scale = Math.min(scale, FrostXRuntime.requestedRenderScale());
		}
		return Math.max(MIN_SCALE, Math.min(1.0, scale));
	}

	/** Called at the start of {@code GameRenderer.renderWorld}, before anything reads the framebuffer. */
	public static void beginWorld(MinecraftClient client) {
		active = false;
		double scale = failed ? 1.0 : wantedScale();
		if (scale >= 0.999) {
			FrostXRuntime.reportActiveRenderScale(1.0);
			return;
		}
		Framebuffer main = client.getFramebuffer();
		int w = Math.max(1, (int) Math.round(main.textureWidth * scale));
		int h = Math.max(1, (int) Math.round(main.textureHeight * scale));
		try {
			if (target == null) {
				target = new SimpleFramebuffer("FrostX scaled world", w, h, true);
			} else if (target.textureWidth != w || target.textureHeight != h) {
				target.resize(w, h);
			}
		} catch (Throwable t) {
			disable("could not create the scaled framebuffer", t);
			return;
		}
		active = true;
		FrostXRuntime.reportActiveRenderScale((double) w / main.textureWidth);
	}

	/** Called when {@code GameRenderer.renderWorld} returns: stretch the world onto the real framebuffer. */
	public static void endWorld(MinecraftClient client) {
		if (!active) return;
		active = false;
		SimpleFramebuffer src = target;
		Framebuffer dst = client.getFramebuffer();
		if (src == null) return;
		try {
			int srcTex = ((GlTexture) src.getColorAttachment()).getGlId();
			int dstTex = ((GlTexture) dst.getColorAttachment()).getGlId();
			if (readFbo == 0) {
				readFbo = GL30.glGenFramebuffers();
				drawFbo = GL30.glGenFramebuffers();
			}
			GlStateManager._disableScissorTest();
			GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
			GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, srcTex, 0);
			GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
			GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dstTex, 0);
			int filter = FrostXConfig.get().upscaleFilter == UpscaleFilter.NEAREST ? GL11.GL_NEAREST : GL11.GL_LINEAR;
			GL30.glBlitFramebuffer(0, 0, src.textureWidth, src.textureHeight,
					0, 0, dst.textureWidth, dst.textureHeight, GL11.GL_COLOR_BUFFER_BIT, filter);
			GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		} catch (Throwable t) {
			disable("upscaling failed", t);
		}
	}

	/** While the world renders at reduced resolution this replaces the main framebuffer. */
	@Nullable
	public static Framebuffer override() {
		return active ? target : null;
	}

	public static boolean isActive() {
		return active;
	}

	private static void disable(String what, Throwable t) {
		failed = true;
		active = false;
		FrostXRuntime.reportActiveRenderScale(1.0);
		FrostX.LOGGER.error("[FrostX] Render scale disabled: {}", what, t);
	}
}
