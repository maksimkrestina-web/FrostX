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
 * The pictures of all blocks in one texture, 128 by 128 places with 16 by 16 points each. Place 0 is empty. Smaller
 * versions of each picture are averaged here, within the picture, so nothing of its neighbours gets in.
 */
final class Pictures {
	static final int ROW = 128, PLACES = ROW * ROW, MIPS = 5;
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

	private static void upload(int x, int y, int[] picture) {
		int[] p = picture;
		for (int mip = 0, size = SIZE; mip < MIPS; mip++, size >>= 1) {
			bytes.clear();
			for (int i = 0; i < size * size; i++) bytes.put((byte) (p[i] >> 16)).put((byte) (p[i] >> 8)).put((byte) p[i]).put((byte) (p[i] >>> 24));
			bytes.flip();
			RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, bytes, NativeImage.Format.RGBA, mip, 0, x * size, y * size, size, size);
			if (size > 1) p = half(p, size);
		}
	}

	private static int[] half(int[] p, int size) {
		int h = size / 2;
		int[] out = new int[h * h];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < h; x++) {
				int i = y * 2 * size + x * 2, c = 0;
				int[] four = {p[i], p[i + 1], p[i + size], p[i + size + 1]};
				for (int s = 0; s < 32; s += 8) {
					int sum = 0;
					for (int q : four) {
						int v = q >>> s & 255;
						sum += s == 24 ? v : v * v;
					}
					c |= (s == 24 ? (sum + 2) / 4 : (int) (Math.sqrt(sum / 4f) + 0.5f)) << s;
				}
				out[y * h + x] = c;
			}
		}
		return out;
	}
}
