package dev.nitrogenium.far;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import dev.nitrogenium.mesh.Swatch;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * The pictures of all blocks in one texture, 128 by 128 places with 16 by 16 points each. Place 0 is empty. The smaller
 * versions of each are the ones the game has of the block's textures.
 */
final class Pictures {
	static final int ROW = 128, PLACES = ROW * ROW, MIPS = Swatch.MIPS;
	private static final int SIZE = Swatch.SIZE;

	private static final ArrayDeque<Swatch> NEW = new ArrayDeque<>();
	private static GpuTexture texture;
	private static GpuTextureView view;
	private static ByteBuffer bytes;

	private Pictures() {
	}

	/** Goes to the texture when it is needed next. */
	static void add(Swatch s) {
		if (s.number == 0) NEW.clear();
		NEW.add(s);
	}

	/** Render thread, outside a pass. */
	static GpuTextureView view() {
		if (texture == null) {
			texture = RenderSystem.getDevice().createTexture(() -> "nitrogenium far pictures", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, ROW * SIZE, ROW * SIZE, 1, MIPS);
			view = RenderSystem.getDevice().createTextureView(texture);
			bytes = MemoryUtil.memAlloc(SIZE * SIZE * 4);
		}
		for (Swatch s; (s = NEW.poll()) != null; ) {
			for (int v = 0; v < Swatch.VIEWS; v++) {
				int n = 1 + s.number * Swatch.VIEWS + v;
				if (n < PLACES) upload(n % ROW, n / ROW, s.pictures[v]);
			}
			s.pictures = null;
		}
		return view;
	}

	private static void upload(int x, int y, int[][] picture) {
		for (int mip = 0, size = SIZE; mip < MIPS; mip++, size >>= 1) {
			int[] p = picture[mip];
			bytes.clear();
			for (int i = 0; i < size * size; i++) bytes.put((byte) (p[i] >> 16)).put((byte) (p[i] >> 8)).put((byte) p[i]).put((byte) (p[i] >>> 24));
			bytes.flip();
			RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, bytes, NativeImage.Format.RGBA, mip, 0, x * size, y * size, size, size);
		}
	}
}
