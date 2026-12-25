package dev.nitrogenium.compat;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/**
 * A texture drawn by code: pixels in memory plus the GPU copy. Minecraft 26.4 dropped its own class of
 * this name; textures registered from outside are now owned by whoever made them, so replacing or
 * releasing an id frees the previous texture here.
 */
public final class DynamicTexture {
	private static final Map<Identifier, DynamicTexture> REGISTERED = new HashMap<>();

	private NativeImage pixels;
	private final TextureResources gpu;

	public DynamicTexture(Supplier<String> label, int width, int height, boolean clear) {
		this(label, new NativeImage(width, height, clear));
	}

	/** Takes over {@code image} and uploads it. */
	public DynamicTexture(Supplier<String> label, NativeImage image) {
		pixels = image;
		gpu = TextureResources.from2dImage(label, image);
	}

	/** Null after {@link #close}. */
	public NativeImage getPixels() {
		return pixels;
	}

	public void upload() {
		if (pixels != null) pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), gpu.texture());
	}

	/** Makes the texture available under {@code id}; one registered there before is freed. */
	public void register(Minecraft client, Identifier id) {
		client.getTextureManager().registerProvider(id, new ExternalTextureProvider(gpu));
		DynamicTexture old = REGISTERED.put(id, this);
		if (old != null && old != this) old.close();
	}

	public static void release(Minecraft client, Identifier id) {
		client.getTextureManager().release(id);
		DynamicTexture t = REGISTERED.remove(id);
		if (t != null) t.close();
	}

	private void close() {
		if (pixels == null) return;
		pixels.close();
		pixels = null;
		gpu.close();
	}
}
