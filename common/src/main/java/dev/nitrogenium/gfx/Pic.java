package dev.nitrogenium.gfx;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;

/** A picture on the graphics card. */
public final class Pic implements AutoCloseable {
	final GpuTexture texture;
	final GpuTextureView view;
	/** It belongs to the game. */
	private final boolean lent;
	private Shown shown;
	private Identifier name;

	private Pic(GpuTexture texture, GpuTextureView view, boolean lent) {
		this.texture = texture;
		this.view = view;
		this.lent = lent;
	}

	private static Pic make(String name, TextureFormat format, int w, int h, int mips) {
		GpuDevice d = RenderSystem.getDevice();
		GpuTexture t = d.createTexture(() -> "nitrogenium " + name, GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC, format, w, h, 1, mips);
		return new Pic(t, d.createTextureView(t), false);
	}

	/** Colours, with so many smaller copies (the picture itself is the first). */
	public static Pic color(String name, int w, int h, int mips) {
		return make(name, TextureFormat.RGBA8, w, h, mips);
	}

	public static Pic depth(String name, int w, int h) {
		return make(name, TextureFormat.DEPTH32, w, h, 1);
	}

	// ---- the game's own, asked for anew in every frame

	/** What the world is being drawn into. */
	public static Pic screen() {
		var t = Minecraft.getInstance().getMainRenderTarget();
		return new Pic(t.getColorTexture(), t.getColorTextureView(), true);
	}

	public static Pic screenDepth() {
		var t = Minecraft.getInstance().getMainRenderTarget();
		return new Pic(t.getDepthTexture(), t.getDepthTextureView(), true);
	}

	/**
	 * What is seen where nothing is, if the game keeps it apart until everything solid is drawn. Null: it is on the screen already, as in
	 * most versions.
	 */
	public static Pic behind() {
		return null;
	}

	/** The textures of all blocks. */
	public static Pic blocks() {
		AbstractTexture t = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
		return new Pic(t.getTexture(), t.getTextureView(), true);
	}

	/** How bright lamps and sky make things: 16 by 16. */
	public static Pic light() {
		GpuTextureView v = Minecraft.getInstance().gameRenderer.lightTexture().getTextureView();
		return new Pic(v.texture(), v, true);
	}

	// ----

	public int width() {
		return texture.getWidth(0);
	}

	public int height() {
		return texture.getHeight(0);
	}

	/** Its number for OpenGL. */
	public int gl() {
		return ((GlTexture) texture).glId();
	}

	/** Red, green, blue and how solid, one byte each. */
	public void write(ByteBuffer rgba, int mip, int x, int y, int w, int h) {
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, rgba, NativeImage.Format.RGBA, mip, 0, x, y, w, h);
	}

	/** Becomes what is on the screen now; both have to be of the same size. */
	public void copyScreen() {
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(screen().texture, texture, 0, 0, 0, 0, 0, width(), height());
	}

	private static final class Shown extends AbstractTexture {
		private Shown(Pic p) {
			texture = p.texture;
			textureView = p.view;
			sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		@Override
		public void close() { // the picture belongs to somebody else
			texture = null;
			textureView = null;
		}
	}

	/** The interface can draw it under this name from now on. */
	public void show(Identifier name) {
		this.name = name;
		shown = new Shown(this);
		Minecraft.getInstance().getTextureManager().register(name, shown);
	}

	@Override
	public void close() {
		if (lent) return;
		if (shown != null) Minecraft.getInstance().getTextureManager().release(name);
		shown = null;
		view.close();
		texture.close();
	}
}
