package dev.nitrogenium.render.anim;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

/**
 * Animated block textures that only terrain uses (water, lava, nether portal) do not advance while no
 * section drawn in the last frame contains them: no frame change, no copy into the atlas.
 * <p>
 * When a section is meshed, the texture coordinates of its quads are checked against the atlas
 * rectangles of those sprites, and the result travels with the section's vertex buffer as a bit
 * mask. Every drawn section adds its mask to the frame's set; the client tick then advances only the
 * animators whose sprite was in it. A paused animation simply continues from its frame when it comes
 * into view again (the frame shown is always a real one, nothing jumps or tears). Sprites that also
 * appear outside terrain (fire on burning mobs, sea lanterns in the inventory, any texture a resource
 * pack animates) are not tracked and always animate. Sections meshed before the table existed carry
 * no mask and make every tracked sprite animate, so nothing is ever frozen by missing information.
 */
public final class AnimationVisibility {
	/** Set in every mask that was computed with the current table (0 = unknown: animate everything). */
	public static final int COMPUTED = 1 << 31;
	/** Sprites tracked, by bit. Only textures nothing but terrain draws. */
	static final String[] TRACKED = {"block/water_still", "block/water_flow", "block/lava_still", "block/lava_flow", "block/nether_portal"};
	private static final int ALL = (1 << TRACKED.length) - 1;

	/** minU, minV, maxU, maxV per tracked sprite (NaN when the atlas lacks it); null until the atlas exists. */
	private static volatile float[] rects;
	// render thread
	private static int drawnMask;
	private static boolean unknownDrawn;
	private static volatile int visibleMask = ALL;

	private AnimationVisibility() {
	}

	/** Bit of a sprite id, or -1 if it is not tracked. */
	public static byte bitOf(ResourceLocation id) {
		if (id == null || !"minecraft".equals(id.getNamespace())) return -1;
		String path = id.getPath();
		for (int i = 0; i < TRACKED.length; i++) {
			if (TRACKED[i].equals(path)) return (byte) i;
		}
		return -1;
	}

	/**
	 * Render thread, start of the terrain draw list: publishes the last frame's set for the client
	 * tick and refreshes the atlas rectangles (they change with a resource reload).
	 */
	public static void beginFrame(Minecraft client) {
		visibleMask = unknownDrawn ? ALL : drawnMask & ALL;
		drawnMask = 0;
		unknownDrawn = false;
		refreshRects(client);
	}

	/** Render thread: a section's vertex buffer is drawn this frame. */
	public static void markDrawn(int mask) {
		if ((mask & COMPUTED) == 0) unknownDrawn = true;
		else drawnMask |= mask;
	}

	/** Client tick: whether the animator of the tracked sprite {@code bit} advances (-1: not tracked). */
	public static boolean shouldTick(int bit) {
		if (bit < 0 || !NitrogeniumConfig.get().animateOnlyVisible) return true;
		return (visibleMask & (1 << bit)) != 0;
	}

	private static final float[] SCRATCH = new float[TRACKED.length * 4];

	private static void refreshRects(Minecraft client) {
		TextureAtlas atlas;
		try {
			AbstractTexture t = client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
			atlas = t instanceof TextureAtlas a ? a : null;
		} catch (Throwable e) {
			atlas = null;
		}
		if (atlas == null) return;
		TextureAtlasSprite missing = atlas.getSprite(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation());
		float[] s = SCRATCH;
		for (int i = 0; i < TRACKED.length; i++) {
			TextureAtlasSprite sp = atlas.getSprite(ResourceLocation.fromNamespaceAndPath("minecraft", TRACKED[i]));
			boolean ok = sp != null && sp != missing;
			s[i * 4] = ok ? sp.getU0() : Float.NaN;
			s[i * 4 + 1] = ok ? sp.getV0() : Float.NaN;
			s[i * 4 + 2] = ok ? sp.getU1() : Float.NaN;
			s[i * 4 + 3] = ok ? sp.getV1() : Float.NaN;
		}
		float[] cur = rects;
		if (cur == null || !java.util.Arrays.equals(cur, s)) rects = s.clone();
	}

	/**
	 * Build worker: which tracked sprites the mesh uses ({@link #COMPUTED} set), or 0 if that cannot
	 * be told (no table yet, unusual vertex format).
	 */
	public static int scan(MeshData built) {
		float[] r = rects;
		if (r == null) return 0;
		MeshData.DrawState params = built.drawState();
		if (params.mode() != VertexFormat.Mode.QUADS) return 0;
		VertexFormat format = params.format();
		if (!format.contains(VertexFormatElement.UV0) || VertexFormatElement.UV0.type() != VertexFormatElement.Type.FLOAT) return 0;
		int stride = format.getVertexSize();
		int quads = params.vertexCount() / 4;
		ByteBuffer buf = built.vertexBuffer();
		if (quads <= 0 || buf.remaining() < quads * 4 * stride) return 0;
		ByteBuffer b = buf.duplicate().order(ByteOrder.nativeOrder());
		int at = buf.position() + format.getOffset(VertexFormatElement.UV0);
		int quadBytes = stride * 4;
		int mask = 0;
		for (int q = 0; q < quads && mask != ALL; q++, at += quadBytes) {
			float u = b.getFloat(at), v = b.getFloat(at + 4);
			for (int i = 0; i < TRACKED.length; i++) {
				int k = i * 4;
				// NaN bounds never match
				if (u >= r[k] && u <= r[k + 2] && v >= r[k + 1] && v <= r[k + 3]) mask |= 1 << i;
			}
		}
		return mask | COMPUTED;
	}
}
