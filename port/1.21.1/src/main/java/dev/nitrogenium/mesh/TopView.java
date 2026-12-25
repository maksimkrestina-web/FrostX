package dev.nitrogenium.mesh;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a block looks like from straight above, for the maps: its real model with its real texture, seen through 64 points.
 * The part that takes the colour of the biome is kept apart from the rest, so grass is as green as the grass around the
 * player. Worked out once for each block state on the main thread (the textures belong to it), read by any thread.
 */
public final class TopView {
	private static final int GRID = 8;
	private static final TopView NOTHING = new TopView(null, 0f, 0f, 0f, 0f, 0f, 0f, 0f, -1);

	private static final Map<BlockState, TopView> KNOWN = new ConcurrentHashMap<>();
	private static final Set<BlockState> WANTED = ConcurrentHashMap.newKeySet();
	private static volatile Looks looks;
	private static Map<?, TextureAtlasSprite> atlas;
	private static TextureAtlasSprite[] sprites;
	private static volatile int generation;

	/** Light of the part with its own colour and of the part that takes the biome's, each times how much it covers. */
	public final float r, g, b, tr, tg, tb;
	/** How much of the ground it hides, 0 to 1. */
	public final float cover;
	private final int tint;
	private final Look look;

	private TopView(Look look, float r, float g, float b, float tr, float tg, float tb, float cover, int tint) {
		this.look = look;
		this.r = r;
		this.g = g;
		this.b = b;
		this.tr = tr;
		this.tg = tg;
		this.tb = tb;
		this.cover = cover;
		this.tint = tint;
	}

	/** Any thread. Null if the main thread has to look at it first; it will. */
	public static TopView of(BlockState s) {
		TopView v = KNOWN.get(s);
		if (v == null) WANTED.add(s);
		return v;
	}

	/** Another one: textures or models have changed since. */
	public static int generation() {
		return generation;
	}

	/** Whether a part of it takes the colour of the biome. */
	public boolean tinted() {
		return tint >= 0;
	}

	/** That colour at a place. Any thread. */
	public int tint(ClientLevel level, BlockPos pos) {
		Looks l = looks;
		return l == null || look == null ? -1 : l.colors.getColor(look.state, level, pos, tint);
	}

	/** Main thread: looks at blocks somebody asked for, for about that long. */
	public static void work(ClientLevel level, long nanos) {
		if (!ready(level) || WANTED.isEmpty()) return;
		long end = System.nanoTime() + nanos;
		for (var i = WANTED.iterator(); i.hasNext() && System.nanoTime() < end; ) {
			BlockState s = i.next();
			TopView v;
			try {
				v = make(level, s);
			} catch (RuntimeException e) {
				v = plain(level, s);
			}
			KNOWN.put(s, v);
			i.remove();
		}
	}

	/** Main thread: has the block textures of now at hand, false if there are none. */
	static boolean ready(ClientLevel level) {
		if (!(Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS) instanceof TextureAtlas a)) return false;
		if (a.texturesByName != atlas || looks == null) {
			atlas = a.texturesByName;
			sprites = a.texturesByName.values().toArray(new TextureAtlasSprite[0]);
			looks = new Looks(level);
			last = null;
			KNOWN.clear();
			generation++;
		}
		return true;
	}

	static Looks looks() {
		return looks;
	}

	/** The world is gone. */
	public static void clear() {
		looks = null;
		atlas = null;
		sprites = null;
		last = null;
		KNOWN.clear();
		WANTED.clear();
		generation++;
	}

	/** Models only another mod understands: the colour the game's own paper map has for the block. */
	private static TopView plain(ClientLevel level, BlockState s) {
		int c;
		try {
			c = s.getMapColor(level, BlockPos.ZERO).col;
		} catch (RuntimeException e) {
			c = 0x808080;
		}
		return c == 0 ? NOTHING : new TopView(null, light(c >> 16 & 255), light(c >> 8 & 255), light(c & 255), 0f, 0f, 0f, 1f, -1);
	}

	private static TopView make(ClientLevel level, BlockState s) {
		if (s.isAir()) return NOTHING;
		Look l = looks.fresh(s);
		if (l.parts == null || l.parts.length == 0 || l.parts[0].length == 0) return (l.cell & Look.SHOWN) == 0 || l.liquid != 0 ? NOTHING : plain(level, s);
		float[] sum = new float[7];
		int tint = -1;
		int count = 0;
		for (Part p : l.parts[0]) for (Side[] side : p.sides) count += side.length;
		Side[] all = new Side[count];
		count = 0;
		for (Part p : l.parts[0]) for (Side[] side : p.sides) for (Side q : side) {
			all[count++] = q;
			if (q.tint >= 0) tint = q.tint;
		}
		// downwards at each point, the highest first
		float[] y = new float[count], u = new float[count], v = new float[count], at = new float[3];
		int[] order = new int[count];
		for (int j = 0; j < GRID; j++) {
			for (int i = 0; i < GRID; i++) {
				int n = 0;
				for (int q = 0; q < count; q++) {
					if (all[q].ny < 0.01f || !hit(all[q], (i + 0.5f) / GRID, (j + 0.5f) / GRID, at)) continue;
					int k = n++;
					while (k > 0 && y[order[k - 1]] < at[0]) order[k] = order[--k];
					order[k] = q;
					y[q] = at[0];
					u[q] = at[1];
					v[q] = at[2];
				}
				float left = 1f;
				for (int k = 0; k < n && left > 0.01f; k++) left *= 1f - look(all[order[k]], u[order[k]], v[order[k]], left, sum);
			}
		}
		for (int k = 0; k < 7; k++) sum[k] /= GRID * GRID;
		if (sum[6] < 0.02f) {
			// nothing lies flat: plants, panes. Seen a little from the side they give the ground their colour
			java.util.Arrays.fill(sum, 0f);
			for (int q = 0; q < count; q++) {
				Side s0 = all[q];
				for (int j = 0; j < GRID; j++) {
					for (int i = 0; i < GRID; i++) {
						float a = (i + 0.5f) / GRID, b = (j + 0.5f) / GRID;
						look(s0, mix(s0.uv0 & 0xffff, s0.uv1 & 0xffff, s0.uv2 & 0xffff, a, b), mix(s0.uv0 >>> 16, s0.uv1 >>> 16, s0.uv2 >>> 16, a, b), 1f, sum);
					}
				}
			}
			float part = sum[6] / (count * GRID * GRID);
			if (part < 0.01f) return NOTHING;
			float scale = Math.min(0.55f, 0.15f + part) / sum[6];
			for (int k = 0; k < 7; k++) sum[k] *= scale;
		}
		return new TopView(l, sum[0], sum[1], sum[2], sum[3], sum[4], sum[5], Math.min(1f, sum[6]), tint);
	}

	/** Across a quad: from its second corner to the first and to the third. */
	private static float mix(int c0, int c1, int c2, float a, float b) {
		return (c1 + (c0 - c1) * a + (c2 - c1) * b) / 65536f;
	}

	/** Where a line straight down meets a quad: height and texture. */
	private static boolean hit(Side q, float x, float z, float[] at) {
		return hit(q, q.xy0, q.z0, q.y0, q.uv0, q.xy1, q.z1, q.y1, q.uv1, q.xy2, q.z2, q.y2, q.uv2, x, z, at)
				|| hit(q, q.xy0, q.z0, q.y0, q.uv0, q.xy2, q.z2, q.y2, q.uv2, q.xy3, q.z3, q.y3, q.uv3, x, z, at);
	}

	static float place(int p) {
		return (p & 0xffff) / 2048f - 8f;
	}

	private static boolean hit(Side q, int xy0, int z0, float y0, int uv0, int xy1, int z1, float y1, int uv1, int xy2, int z2, float y2, int uv2, float x, float z, float[] at) {
		float ax = place(xy0), az = place(z0), bx = place(xy1) - ax, bz = place(z1) - az, cx = place(xy2) - ax, cz = place(z2) - az;
		float d = bx * cz - bz * cx;
		if (Math.abs(d) < 1e-6f) return false;
		float px = x - ax, pz = z - az, b = (px * cz - pz * cx) / d, c = (bx * pz - bz * px) / d;
		if (b < 0f || c < 0f || b + c > 1f) return false;
		float a = 1f - b - c;
		at[0] = a * y0 + b * y1 + c * y2;
		at[1] = (a * (uv0 & 0xffff) + b * (uv1 & 0xffff) + c * (uv2 & 0xffff)) / 65536f;
		at[2] = (a * (uv0 >>> 16) + b * (uv1 >>> 16) + c * (uv2 >>> 16)) / 65536f;
		return true;
	}

	/** Adds a point of a texture to the sum; how much it hides of what is behind. */
	private static float look(Side side, float u, float v, float left, float[] sum) {
		TextureAtlasSprite t = sprite(u, v);
		if (t == null) return 0f;
		SpriteContents c = t.contents();
		NativeImage image = c.originalImage;
		int x = Math.clamp((int) ((u - t.getU0()) / (t.getU1() - t.getU0()) * c.width()), 0, c.width() - 1);
		int y = Math.clamp((int) ((v - t.getV0()) / (t.getV1() - t.getV0()) * c.height()), 0, c.height() - 1);
		int q = image.getPixelRGBA(x, y), p = q & 0xFF00FF00 | q >> 16 & 255 | (q & 255) << 16;
		float a = (p >>> 24) / 255f;
		if (a < 0.1f) return 0f;
		int to = side.tint >= 0 ? 3 : 0;
		sum[to] += left * a * light(p >> 16 & 255);
		sum[to + 1] += left * a * light(p >> 8 & 255);
		sum[to + 2] += left * a * light(p & 255);
		sum[6] += left * a;
		return a;
	}

	private static TextureAtlasSprite last;

	static TextureAtlasSprite sprite(float u, float v) {
		if (last != null && in(last, u, v)) return last;
		for (TextureAtlasSprite s : sprites) if (in(s, u, v)) return last = s;
		return null;
	}

	private static boolean in(TextureAtlasSprite s, float u, float v) {
		return u >= s.getU0() && u <= s.getU1() && v >= s.getV0() && v <= s.getV1();
	}

	/** Colours are averaged as light, not as numbers: otherwise mixtures come out too dark. */
	public static float light(int c) {
		return c * c / 65025f;
	}
}
