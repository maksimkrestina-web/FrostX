package dev.nitrogenium.gfx;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.resources.Identifier;

import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * A picture of any size that takes the place of the window while the world is drawn, and that can be read back without waiting for
 * the card.
 */
public final class Canvas implements AutoCloseable {
	/** So many pictures can be on their way back at once. */
	private static final int WAYS = 3;

	public final int width, height;
	private final TextureTarget target;
	private final GpuBuffer[] back = new GpuBuffer[WAYS];
	private final boolean[] busy = new boolean[WAYS];
	private final Identifier name;
	private int windowWidth, windowHeight;
	private boolean closed;

	public Canvas(Identifier name, int width, int height) {
		this.name = name;
		this.width = width;
		this.height = height;
		target = new TextureTarget("Nitrogenium film", width, height, true);
		GpuTexture color = target.getColorTexture();
		for (int i = 0; i < WAYS; i++) {
			back[i] = RenderSystem.getDevice().createBuffer(() -> "nitrogenium film", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) width * height * color.getFormat().pixelSize());
		}
		Minecraft.getInstance().getTextureManager().register(name, new Shown(color, target.getColorTextureView()));
	}

	public RenderTarget target() {
		return target;
	}

	/** The game takes the window for as large as this picture from now on. */
	public void begin(Minecraft client) {
		var w = client.getWindow();
		windowWidth = w.getWidth();
		windowHeight = w.getHeight();
		w.setWidth(width);
		w.setHeight(height);
		RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(target.getColorTexture(), 0xFF000000, target.getDepthTexture(), 1.0);
	}

	public void end(Minecraft client) {
		client.getWindow().setWidth(windowWidth);
		client.getWindow().setHeight(windowHeight);
	}

	/** Whether another picture can be read back now. */
	public boolean free() {
		for (boolean b : busy) if (!b) return true;
		return false;
	}

	/** Nothing is on its way back. */
	public boolean quiet() {
		for (boolean b : busy) if (b) return false;
		return true;
	}

	/** Gives the picture as it is now, red, green, blue and one byte more, the lowest row first, in some frame after this one. */
	public void read(Consumer<ByteBuffer> then) {
		int i = 0;
		while (busy[i]) i++;
		int at = i;
		busy[at] = true;
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		encoder.copyTextureToBuffer(target.getColorTexture(), back[at], 0L, () -> {
			if (!closed) {
				try (GpuBuffer.MappedView view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(back[at], true, false)) {
					then.accept(view.data());
				}
			}
			busy[at] = false;
			if (closed) back[at].close();
		}, 0);
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		Minecraft.getInstance().getTextureManager().release(name);
		target.destroyBuffers();
		for (int i = 0; i < WAYS; i++) if (!busy[i]) back[i].close();
	}

	/** For the interface; the picture itself belongs to the canvas. */
	private static final class Shown extends AbstractTexture {
		private Shown(GpuTexture t, GpuTextureView v) {
			texture = t;
			textureView = v;
			sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
		}

		@Override
		public void close() {
			texture = null;
			textureView = null;
		}
	}
}
