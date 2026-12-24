package dev.nitrogenium.render.scale;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.NitrogeniumConfig.UpscaleFilter;
import dev.nitrogenium.governor.Pace;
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
	private static boolean failed;
	private static double shown = 1;

	private RenderScaler() {
	}

	/** Scale the world should use this frame. */
	public static double wantedScale() {
		if (!dev.nitrogenium.compat.Compat.renderScaleAllowed()) return 1.0;
		// Fabulous graphics composes window-sized layers into the real framebuffer in this version
		if (Minecraft.useShaderTransparency()) return 1.0;
		return Math.max(MIN_SCALE, Math.min(1.0, Pace.scale()));
	}

	/** Called at the start of {@code GameRenderer.renderWorld}, before anything reads the framebuffer. */
	public static void beginWorld(Minecraft client) {
		active = false;
		boolean light = Lighting.prepare(client);
		double scale = failed ? 1.0 : wantedScale();
		if (scale >= 0.999 && !light) {
			shown = 1;
			return;
		}
		RenderTarget main = client.getMainRenderTarget();
		int w = Math.max(1, (int) Math.round(main.width * scale));
		int h = Math.max(1, (int) Math.round(main.height * scale));
		try {
			if (target != null && bright != light) {
				target.destroyBuffers();
				target = null;
			}
			boolean made = target == null || target.width != w || target.height != h;
			if (target == null) target = new TextureTarget(w, h, true, Minecraft.ON_OSX);
			else if (made) target.resize(w, h, Minecraft.ON_OSX);
			if (made && light) Lighting.makeBright(target);
			bright = light;
		} catch (Throwable t) {
			if (light) Lighting.abort("target of the world", t);
			else disable("could not create the scaled framebuffer", t);
			return;
		}
		active = true;
		// 1.21.1 draws into whatever framebuffer is bound: bind ours, with its viewport
		target.bindWrite(true);
		shown = (double) w / main.width;
	}

	/** Called when {@code GameRenderer.renderWorld} returns: stretch the world onto the real framebuffer. */
	public static void endWorld(Minecraft client) {
		if (!active) return;
		active = false;
		TextureTarget src = target;
		RenderTarget dst = client.getMainRenderTarget();
		if (src == null) return;
		if (bright && Lighting.finish(dst)) {
			dst.bindWrite(true);
			return;
		}
		try {
			GlStateManager._disableScissorTest();
			// "Smooth": clamped bicubic in a shader (crisp edges, no halos); falls back to the bilinear
			// blit below if it cannot run. "Pixelated" stays a nearest-neighbour blit.
			if (NitrogeniumConfig.get().upscaleFilter != UpscaleFilter.NEAREST
					&& dev.nitrogenium.render.post.Upscaler.upscale(src.getColorTextureId(), src.width, src.height,
					dst.getColorTextureId(), dst.width, dst.height, window(dst))) {
				return;
			}
			GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, src.frameBufferId);
			GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dst.frameBufferId);
			int filter = NitrogeniumConfig.get().upscaleFilter == UpscaleFilter.NEAREST ? GL11.GL_NEAREST : GL11.GL_LINEAR;
			GL30.glBlitFramebuffer(0, 0, src.width, src.height,
					0, 0, dst.width, dst.height, GL11.GL_COLOR_BUFFER_BIT, filter);
		} catch (Throwable t) {
			disable("upscaling failed", t);
		} finally {
			dst.bindWrite(true); // the GUI goes to the real framebuffer at full size
		}
	}

	/**
	 * Clears the window's picture, which leaves it in place: the world and then the interface go into it in one pass. The
	 * framebuffer that is in place.
	 */
	private static int window(RenderTarget to) {
		to.bindWrite(true);
		GlStateManager._disableScissorTest();
		GlStateManager._depthMask(true);
		GlStateManager._clearDepth(1.0);
		GlStateManager._clear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
		return to.frameBufferId;
	}

	/** While the world renders at reduced resolution this replaces the main framebuffer. */
	@Nullable
	public static RenderTarget override() {
		return active ? target : null;
	}

	/** The scale the world was last drawn at. */
	public static double scale() {
		return shown;
	}

	public static boolean isActive() {
		return active;
	}

	private static void disable(String what, Throwable t) {
		failed = true;
		active = false;
		shown = 1;
		Nitrogenium.LOGGER.error("[Nitrogenium] Render scale disabled: {}", what, t);
		dev.nitrogenium.core.Faults.report("render_scale");
	}
}
