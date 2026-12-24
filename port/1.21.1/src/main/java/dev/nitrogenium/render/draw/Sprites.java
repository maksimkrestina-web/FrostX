package dev.nitrogenium.render.draw;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

/**
 * Hearts, food, armour, the bars: all from one texture, and yet the game draws every half heart on its own. While the
 * player's bars are drawn, pictures from one texture are put together and drawn as one, in their order. As soon as
 * something else is drawn or looks different (blending, colour), what is there goes first. Render thread only.
 */
public final class Sprites {
	private static final ByteBufferBuilder MEMORY = new ByteBufferBuilder(1 << 14);

	private static boolean collecting;
	private static BufferBuilder open;
	private static ResourceLocation texture;
	/** How the first of them was meant to be drawn. */
	private static boolean blend;
	private static int srcRgb, dstRgb, srcAlpha, dstAlpha;
	private static final float[] COLOR = new float[4];

	private Sprites() {
	}

	public static void begin() {
		collecting = true;
	}

	public static void end() {
		draw();
		collecting = false;
	}

	/** False if the game has to draw this one. */
	public static boolean add(ResourceLocation from, Matrix4f pose, float x0, float x1, float y0, float y1, float z, float u0, float u1, float v0, float v1) {
		if (!collecting) return false;
		if (open != null && !(from.equals(texture) && same())) draw();
		if (open == null) {
			texture = from;
			blend = GlStateManager.BLEND.mode.enabled;
			srcRgb = GlStateManager.BLEND.srcRgb;
			dstRgb = GlStateManager.BLEND.dstRgb;
			srcAlpha = GlStateManager.BLEND.srcAlpha;
			dstAlpha = GlStateManager.BLEND.dstAlpha;
			System.arraycopy(RenderSystem.getShaderColor(), 0, COLOR, 0, 4);
			open = new BufferBuilder(MEMORY, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
		}
		open.addVertex(pose, x0, y0, z).setUv(u0, v0);
		open.addVertex(pose, x0, y1, z).setUv(u0, v1);
		open.addVertex(pose, x1, y1, z).setUv(u1, v1);
		open.addVertex(pose, x1, y0, z).setUv(u1, v0);
		return true;
	}

	private static boolean same() {
		if (blend != GlStateManager.BLEND.mode.enabled) return false;
		if (blend && (srcRgb != GlStateManager.BLEND.srcRgb || dstRgb != GlStateManager.BLEND.dstRgb || srcAlpha != GlStateManager.BLEND.srcAlpha || dstAlpha != GlStateManager.BLEND.dstAlpha)) return false;
		float[] now = RenderSystem.getShaderColor();
		return now[0] == COLOR[0] && now[1] == COLOR[1] && now[2] == COLOR[2] && now[3] == COLOR[3];
	}

	/** Draws what is there. Everything is left as it was found: somebody may be in the middle of drawing something else. */
	public static void draw() {
		BufferBuilder all = open;
		if (all == null) return;
		open = null;
		boolean blended = GlStateManager.BLEND.mode.enabled;
		int a = GlStateManager.BLEND.srcRgb, b = GlStateManager.BLEND.dstRgb, c = GlStateManager.BLEND.srcAlpha, d = GlStateManager.BLEND.dstAlpha;
		float[] now = RenderSystem.getShaderColor();
		float red = now[0], green = now[1], blue = now[2], alpha = now[3];
		ShaderInstance shader = RenderSystem.getShader();
		int bound = RenderSystem.getShaderTexture(0);
		if (blend) {
			RenderSystem.enableBlend();
			RenderSystem.blendFuncSeparate(srcRgb, dstRgb, srcAlpha, dstAlpha);
		} else {
			RenderSystem.disableBlend();
		}
		RenderSystem.setShaderColor(COLOR[0], COLOR[1], COLOR[2], COLOR[3]);
		RenderSystem.setShaderTexture(0, texture);
		RenderSystem.setShader(GameRenderer::getPositionTexShader);
		BufferUploader.drawWithShader(all.buildOrThrow());
		RenderSystem.setShader(() -> shader);
		RenderSystem.setShaderTexture(0, bound);
		RenderSystem.setShaderColor(red, green, blue, alpha);
		if (blend) RenderSystem.blendFuncSeparate(a, b, c, d);
		if (blended) RenderSystem.enableBlend();
		else RenderSystem.disableBlend();
	}
}
