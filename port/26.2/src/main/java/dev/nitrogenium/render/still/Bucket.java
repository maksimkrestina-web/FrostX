package dev.nitrogenium.render.still;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.render.light.EntityCapture;
import dev.nitrogenium.render.vertex.Shape;
import dev.nitrogenium.render.vertex.VertexRoom;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;

/** Everything of one render type that is in the picture this frame. */
final class Bucket implements SubmitNodeCollector.CustomGeometryRenderer {
	final RenderType type;
	final int stride;
	private Still.Part[] parts = new Still.Part[16];
	private float[] at = new float[48];
	int size;

	Bucket(RenderType type) {
		this.type = type;
		stride = type.format().getVertexSize();
	}

	void add(Still.Part part, float x, float y, float z) {
		int n = size;
		if (n == parts.length) {
			parts = Arrays.copyOf(parts, n * 2);
			at = Arrays.copyOf(at, n * 6);
		}
		parts[n] = part;
		at[n * 3] = x;
		at[n * 3 + 1] = y;
		at[n * 3 + 2] = z;
		size = n + 1;
	}

	void clear() {
		Arrays.fill(parts, 0, size, null);
		size = 0;
	}

	@Override
	public void render(PoseStack.Pose pose, VertexConsumer out) {
		VertexRoom room = out instanceof VertexRoom r ? r : null;
		boolean creature = stride == Shape.VERTEX, shadow = creature && EntityCapture.capturing();
		int words = (stride - 12) / 8;
		for (int i = 0; i < size; i++) {
			Still.Part part = parts[i];
			float x = at[i * 3], y = at[i * 3 + 1], z = at[i * 3 + 2];
			long p = room == null ? 0L : room.nitrogenium$room(part.vertices, type.format());
			if (p == 0L) {
				slowly(part, out, x, y, z, creature);
				continue;
			}
			float[] from = part.at;
			long[] rest = part.rest;
			long first = p;
			for (int v = 0, a = 0, w = 0; v < part.vertices; v++, a += 3) {
				MemoryUtil.memPutFloat(p, from[a] + x);
				MemoryUtil.memPutFloat(p + 4, from[a + 1] + y);
				MemoryUtil.memPutFloat(p + 8, from[a + 2] + z);
				p += 12;
				for (int end = w + words; w < end; w++, p += 8) MemoryUtil.memPutLong(p, rest[w]);
			}
			if (shadow) EntityCapture.add(first, part.vertices);
		}
	}

	/** Number by number, for a buffer that another mod has put in the way. */
	private static void slowly(Still.Part part, VertexConsumer out, float x, float y, float z, boolean creature) {
		for (int v = 0, w = 0; v < part.vertices; v++) {
			float px = part.at[v * 3] + x, py = part.at[v * 3 + 1] + y, pz = part.at[v * 3 + 2] + z;
			long a = part.rest[w++], b = part.rest[w++];
			int abgr = (int) a, color = abgr & 0xFF00FF00 | (abgr & 0xFF0000) >>> 16 | (abgr & 0xFF) << 16;
			float u = Float.intBitsToFloat((int) (a >>> 32)), t = Float.intBitsToFloat((int) b);
			int next = (int) (b >>> 32);
			if (!creature) {
				out.addVertex(px, py, pz).setColor(color).setUv(u, t).setLight(next);
				continue;
			}
			long c = part.rest[w++];
			int normal = (int) (c >>> 32);
			out.addVertex(px, py, pz, color, u, t, next, (int) c, (byte) normal / 127f, (byte) (normal >> 8) / 127f, (byte) (normal >> 16) / 127f);
		}
	}
}
