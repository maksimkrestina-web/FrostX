package dev.nitrogenium.far;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Which chunks around the camera are really drawn right now: there the far world stays away. Everywhere else it is seen, also
 * while a chunk is still being built, so nothing is ever missing. On the GPU a small texture that repeats every 128 chunks.
 */
public final class Cover {
	public static final int SIDE = 128;

	/** 1 where a chunk is drawn; place: (z &amp; 127) * 128 + (x &amp; 127). */
	private final byte[] now = new byte[SIDE * SIDE], sent = new byte[SIDE * SIDE];
	/** 1 where a chunk is drawn and all around it are too: here nothing of the far world is seen, in the others both mix. */
	private final byte[] inner = new byte[SIDE * SIDE], before = new byte[SIDE * SIDE], last = new byte[SIDE * SIDE];
	private int centerX, centerZ, distance;
	private GpuTexture texture;
	private GpuTextureView view;
	private boolean known;

	/** Starts anew: nothing is drawn. */
	void begin(int centerX, int centerZ, int distance) {
		Arrays.fill(now, (byte) 0);
		this.centerX = centerX;
		this.centerZ = centerZ;
		this.distance = Math.min(distance, SIDE / 2 - 2);
	}

	public void set(int x, int z, boolean drawn) {
		now[(z & SIDE - 1) * SIDE + (x & SIDE - 1)] = (byte) (drawn ? 1 : 0);
	}

	/** All chunks are set. */
	void end() {
		if (Arrays.equals(now, before)) return;
		System.arraycopy(now, 0, before, 0, now.length);
		System.arraycopy(inner, 0, last, 0, inner.length);
		Arrays.fill(inner, (byte) 0);
		for (int z = centerZ - distance; z <= centerZ + distance; z++) {
			for (int x = centerX - distance; x <= centerX + distance; x++) {
				int all = 0;
				for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) all += now[(z + j & SIDE - 1) * SIDE + (x + i & SIDE - 1)];
				if (all == 9) inner[(z & SIDE - 1) * SIDE + (x & SIDE - 1)] = 1;
			}
		}
		revision++;
		for (int i = 0; i < inner.length && !lost; i++) lost = last[i] != 0 && inner[i] == 0;
	}

	private int revision;
	private boolean lost;

	/** Counts up with every change. */
	int revision() {
		return revision;
	}

	/** Whether a chunk that was hidden has come to light since {@link #seen}. */
	boolean lost() {
		return lost;
	}

	void seen() {
		lost = false;
	}

	/** Whether any of these chunks of a field of level 0 (a bit for each) can be seen as a part of the far world. */
	boolean shows(int x, int z, int mask) {
		for (int i = 0; i < 16; i++) if ((mask >> i & 1) != 0 && !inner((x << 2) + (i & 3), (z << 2) + (i >> 2))) return true;
		return false;
	}

	private boolean inner(int x, int z) {
		return Math.abs(x - centerX) <= distance && Math.abs(z - centerZ) <= distance && inner[(z & SIDE - 1) * SIDE + (x & SIDE - 1)] != 0;
	}

	public boolean get(int x, int z) {
		return Math.abs(x - centerX) <= distance && Math.abs(z - centerZ) <= distance && now[(z & SIDE - 1) * SIDE + (x & SIDE - 1)] != 0;
	}

	/** Whether a field comes near the chunks that are drawn, with one more around them. */
	boolean touches(int level, int x, int z) {
		int s = level + 2, d = distance + 1;
		return (x + 1 << s) > centerX - d && x << s <= centerX + d && (z + 1 << s) > centerZ - d && z << s <= centerZ + d;
	}

	/** Of a field of level 0: 0 nothing, 1 a part, 2 all of it is drawn already and away from the edge. */
	int state(int x, int z) {
		int n = 0, whole = 0;
		for (int j = 0; j < 4; j++) {
			for (int i = 0; i < 4; i++) {
				if (get((x << 2) + i, (z << 2) + j)) n++;
				if (inner((x << 2) + i, (z << 2) + j)) whole++;
			}
		}
		return n == 0 ? 0 : whole == 16 ? 2 : 1;
	}

	/** Chunks from the edge of what is drawn to the middle of a field of level 0. */
	int depth(int x, int z) {
		return distance - Math.max(Math.abs((x << 2) + 2 - centerX), Math.abs((z << 2) + 2 - centerZ));
	}

	/** Whether something of the far world may be seen next to the camera. */
	boolean openHere() {
		for (int z = -1; z <= 1; z++) for (int x = -1; x <= 1; x++) if (!inner(centerX + x, centerZ + z)) return true;
		return false;
	}

	int count() {
		int n = 0;
		for (byte b : now) n += b;
		return n;
	}

	/** Render thread, outside a pass. */
	GpuTextureView view() {
		if (texture == null) {
			texture = RenderSystem.getDevice().createTexture(() -> "nitrogenium far cover", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, TextureFormat.RGBA8, SIDE, SIDE, 1, 1);
			view = RenderSystem.getDevice().createTextureView(texture);
			known = false;
		}
		if (!known || !Arrays.equals(now, sent)) {
			ByteBuffer b = MemoryUtil.memAlloc(SIDE * SIDE * 4);
			// red: 1 inside, a half at the edge, 0 outside; between the middles of the chunks this makes a slope
			for (int i = 0; i < now.length; i++) b.putInt(inner[i] != 0 ? -1 : now[i] != 0 ? 0xffffff80 : 0);
			b.flip();
			RenderSystem.getDevice().createCommandEncoder().writeToTexture(texture, b, NativeImage.Format.RGBA, 0, 0, 0, 0, SIDE, SIDE);
			MemoryUtil.memFree(b);
			System.arraycopy(now, 0, sent, 0, now.length);
			known = true;
		}
		return view;
	}
}
