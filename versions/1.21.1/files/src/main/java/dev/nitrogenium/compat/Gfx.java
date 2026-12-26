package dev.nitrogenium.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;

/** The few 2D drawing calls that differ in 1.21.1, with the behaviour the mod's screens expect. */
public final class Gfx {
	private Gfx() {
	}

	/** A textured rectangle with alpha blending; vanilla's own blit leaves blending as it finds it. */
	public static void blit(GuiGraphics c, ResourceLocation tex, int x, int y, float u, float v, int w, int h,
			int regionW, int regionH, int texW, int texH) {
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		c.blit(tex, x, y, w, h, u, v, regionW, regionH, texW, texH);
		RenderSystem.disableBlend();
	}

	/** The same, tinted by an ARGB color. */
	public static void blit(GuiGraphics c, ResourceLocation tex, int x, int y, float u, float v, int w, int h,
			int regionW, int regionH, int texW, int texH, int argb) {
		c.flush();
		RenderSystem.setShaderColor(((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
		blit(c, tex, x, y, u, v, w, h, regionW, regionH, texW, texH);
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
	}

	/** A picture of the interface atlas in a colour. */
	public static void sprite(GuiGraphics c, ResourceLocation id, int x, int y, int w, int h, int argb) {
		c.flush();
		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.setShaderColor((argb >> 16 & 0xFF) / 255f, (argb >> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
		c.blitSprite(id, x, y, w, h);
		RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
		RenderSystem.disableBlend();
	}

	/** A texture that has been drawn into: its first row is the lowest. It covers what is behind it. */
	public static void drawn(GuiGraphics c, ResourceLocation id, int x, int y, int w, int h) {
		c.flush();
		RenderSystem.disableBlend();
		c.blit(id, x, y, w, h, 0f, h, w, -h, w, h);
	}

	/** 1.21.1 draws text with (almost) no alpha as opaque; fading text must simply not be there. */
	private static boolean invisible(int argb) {
		return (argb >>> 24) < 4;
	}

	public static void text(GuiGraphics c, Font font, String s, int x, int y, int argb, boolean shadow) {
		if (!invisible(argb)) c.drawString(font, s, x, y, argb, shadow);
	}

	public static void text(GuiGraphics c, Font font, Component s, int x, int y, int argb, boolean shadow) {
		if (!invisible(argb)) c.drawString(font, s, x, y, argb, shadow);
	}

	public static void text(GuiGraphics c, Font font, FormattedCharSequence s, int x, int y, int argb, boolean shadow) {
		if (!invisible(argb)) c.drawString(font, s, x, y, argb, shadow);
	}

	public static void text(GuiGraphics c, Font font, String s, int x, int y, int argb) {
		text(c, font, s, x, y, argb, true);
	}

	public static void text(GuiGraphics c, Font font, Component s, int x, int y, int argb) {
		text(c, font, s, x, y, argb, true);
	}

	public static void centered(GuiGraphics c, Font font, String s, int x, int y, int argb) {
		if (!invisible(argb)) c.drawCenteredString(font, s, x, y, argb);
	}

	public static void centered(GuiGraphics c, Font font, Component s, int x, int y, int argb) {
		if (!invisible(argb)) c.drawCenteredString(font, s, x, y, argb);
	}

	public static DynamicTexture texture(int w, int h) {
		return new DynamicTexture(w, h, false);
	}

	/** NativeImage stores ABGR here; the mod works in ARGB. */
	public static void setPixel(NativeImage img, int x, int y, int argb) {
		img.setPixelRGBA(x, y, (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF));
	}
}
