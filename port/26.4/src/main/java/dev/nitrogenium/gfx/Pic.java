package dev.nitrogenium.gfx;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;

/** A picture on the graphics card. */
public final class Pic implements AutoCloseable {
	final GpuTexture texture;
	final GpuTextureView view;
	/** It belongs to the game. */
	private final boolean lent;
	private boolean shown;
	private Identifier name;

	private Pic(GpuTexture texture, GpuTextureView view, boolean lent) {
		this.texture = texture;
		this.view = view;
		this.lent = lent;
	}

	private static Pic make(String name, GpuFormat format, int w, int h, int mips) {
		GpuDevice d = RenderSystem.getDevice();
		GpuTexture t = d.createTexture(() -> "nitrogenium " + name, GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC, format, w, h, 1, mips);
		return new Pic(t, d.createTextureView(t), false);
	}

	/** Colours, with so many smaller copies (the picture itself is the first). */
	public static Pic color(String name, int w, int h, int mips) {
		return make(name, GpuFormat.RGBA8_UNORM, w, h, mips);
	}

	public static Pic depth(String name, int w, int h) {
		return make(name, GpuFormat.D32_FLOAT, w, h, 1);
	}

	// ---- the game's own, asked for anew in every frame

	/** What the world is being drawn into. */
	public static Pic screen() {
		var t = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		return new Pic(t.getColorTexture(), t.getColorTextureView(), true);
	}

	public static Pic screenDepth() {
		var t = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		return new Pic(t.getDepthTexture(), t.getDepthTextureView(), true);
	}

	/**
	 * What is seen where nothing is: with its better air the game keeps it apart until everything solid is drawn. Null: it is on the
	 * screen already.
	 */
	public static Pic behind() {
		return sky == null ? null : new Pic(sky.texture(), sky, true);
	}

	private static GpuTextureView sky;

	/** Every frame, before the far land. */
	public static void behind(GpuTextureView view) {
		sky = view;
	}

	/** The textures of all blocks. */
	public static Pic blocks() {
		GpuTextureView v = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView();
		return new Pic(v.texture(), v, true);
	}

	/** How bright lamps and sky make things: 16 by 16. */
	public static Pic light() {
		GpuTextureView v = Minecraft.getInstance().gameRenderer.levelLightmap();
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
		RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, rgba, mip, 0, x, y, w, h);
	}

	/** Becomes what is on the screen now; both have to be of the same size. */
	public void copyScreen() {
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(screen().texture, texture, 0, 0, 0, 0, 0, width(), height());
	}

	/** The interface can draw it under this name from now on. */
	public void show(Identifier name) {
		this.name = name;
		shown = true;
		Minecraft.getInstance().getTextureManager().registerProvider(name, new ExternalTextureProvider(new TextureResources(texture, view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))));
	}

	@Override
	public void close() {
		if (lent) return;
		if (shown) Minecraft.getInstance().getTextureManager().release(name);
		shown = false;
		view.close();
		texture.close();
	}
}
